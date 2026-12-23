package com.manacommunity.api.finance.split;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.finance.service.UpiQr;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.*;
import java.util.regex.Pattern;

/**
 * Split an expense among people. Only the creator and members linked to their own account see a split.
 * Money is not moved here: a member pays the creator by UPI and the creator marks the share received.
 */
@Service
@RequiredArgsConstructor
public class SplitBillService {

    static final Set<String> TYPES = Set.of("EQUAL", "CUSTOM", "PERCENTAGE");
    static final Set<String> CATEGORIES = Set.of("MAINTENANCE", "EVENT", "UTILITY", "FOOD", "OTHER");
    static final Pattern VPA = Pattern.compile("^[a-zA-Z0-9._-]{2,64}@[a-zA-Z][a-zA-Z0-9.-]{1,32}$");

    private final SplitBillRepository repo;
    private final AppUserRepository userRepo;

    public record MemberView(String user_id, String name, String flat, double share_amount, String status, String paid_at,
                             boolean is_you) {}

    public record SplitView(String id, String title, String description, double total_amount, String split_type,
                            String created_by, String created_by_name, List<MemberView> members, double settled_amount,
                            double pending_amount, String status, String created_at, String category, boolean is_creator,
                            boolean has_upi) {}

    public record MemberInput(String user_id, String name, String flat, Double share_amount) {}

    public record CreateRequest(String title, String description, Double total_amount, String split_type,
                                List<MemberInput> members, String category, String payee_vpa) {}

    public record SettleRequest(String member_id, Double amount) {}

    public record SettleResult(String upi_intent_url, String phone_pe_url, String transaction_ref, double amount) {}

    private static String name(AppUser u) {
        String n = u.getName();
        return n == null || n.isBlank() ? "Resident" : n.trim();
    }

    private static Long communityOf(AppUser u) {
        return u.getCommunity() == null ? null : u.getCommunity().getId();
    }

    private static BigDecimal money(Double v) {
        return v == null ? null : BigDecimal.valueOf(v).setScale(2, RoundingMode.HALF_UP);
    }

    SplitView view(SplitBill s, Long viewerId) {
        BigDecimal settled = BigDecimal.ZERO;
        List<MemberView> members = new ArrayList<>();
        for (SplitBillMember m : s.getMembers()) {
            if ("PAID".equals(m.getStatus())) settled = settled.add(m.getShareAmount());
            members.add(new MemberView(String.valueOf(m.getId()), m.getName(), m.getFlat(), m.getShareAmount().doubleValue(),
                    m.getStatus(), m.getPaidAt() == null ? null : m.getPaidAt().toString(),
                    viewerId != null && viewerId.equals(m.getMemberUserId())));
        }
        BigDecimal pending = s.getTotalAmount().subtract(settled).max(BigDecimal.ZERO);
        String status = pending.signum() == 0 ? "SETTLED" : settled.signum() == 0 ? "OPEN" : "PARTIALLY_SETTLED";
        return new SplitView(String.valueOf(s.getId()), s.getTitle(), s.getDescription(), s.getTotalAmount().doubleValue(),
                s.getSplitType(), String.valueOf(s.getCreatedBy()), s.getCreatorName(), members, settled.doubleValue(),
                pending.doubleValue(), status, s.getCreatedAt().toString(), s.getCategory(),
                s.getCreatedBy().equals(viewerId), s.getPayeeVpa() != null);
    }

    @Transactional(readOnly = true)
    public List<SplitView> mine(AppUser user) {
        return repo.findVisibleTo(user.getId()).stream().map(s -> view(s, user.getId())).toList();
    }

    @Transactional
    public SplitView create(AppUser user, CreateRequest req) {
        if (req == null) throw new IllegalArgumentException("Enter the expense details.");
        String title = req.title() == null ? "" : req.title().trim();
        if (title.isEmpty() || title.length() > 150) throw new IllegalArgumentException("Enter a title of up to 150 characters.");
        BigDecimal total = money(req.total_amount());
        if (total == null || total.signum() <= 0 || total.compareTo(new BigDecimal("1000000")) > 0) {
            throw new IllegalArgumentException("Enter an amount between ₹0.01 and ₹10,00,000.");
        }
        String type = req.split_type() == null ? "EQUAL" : req.split_type().trim().toUpperCase(Locale.ROOT);
        if (!TYPES.contains(type)) throw new IllegalArgumentException("Choose how to split the amount.");
        String category = req.category() == null ? "OTHER" : req.category().trim().toUpperCase(Locale.ROOT);
        if (!CATEGORIES.contains(category)) category = "OTHER";
        String vpa = req.payee_vpa() == null || req.payee_vpa().isBlank() ? null : req.payee_vpa().trim();
        if (vpa != null && !VPA.matcher(vpa).matches()) throw new IllegalArgumentException("That UPI ID does not look right (for example name@okbank).");
        List<MemberInput> inputs = req.members() == null ? List.of() : req.members();
        if (inputs.size() < 2 || inputs.size() > 50) throw new IllegalArgumentException("Split between 2 and 50 people.");

        SplitBill s = SplitBill.builder().communityId(communityOf(user)).createdBy(user.getId()).creatorName(name(user))
                .title(title).description(req.description() == null || req.description().isBlank() ? null : req.description().trim())
                .totalAmount(total).splitType(type).category(category).payeeVpa(vpa).build();

        BigDecimal sum = BigDecimal.ZERO;
        boolean creatorIncluded = false;
        for (MemberInput in : inputs) {
            String n = in.name() == null ? "" : in.name().trim();
            if (n.isEmpty() || n.length() > 150) throw new IllegalArgumentException("Every person needs a name.");
            BigDecimal share = money(in.share_amount());
            if (share == null || share.signum() < 0) throw new IllegalArgumentException("Every share must be zero or more.");
            Long linked = linkedUser(in.user_id(), user);
            boolean isCreator = user.getId().equals(linked);
            creatorIncluded |= isCreator;
            SplitBillMember m = SplitBillMember.builder().split(s).memberUserId(linked).name(n)
                    .flat(in.flat() == null || in.flat().isBlank() ? null : in.flat().trim())
                    .shareAmount(share)
                    // The creator's own share is theirs already.
                    .status(isCreator ? "PAID" : "PENDING").paidAt(isCreator ? LocalDateTime.now() : null).build();
            s.getMembers().add(m);
            sum = sum.add(share);
        }
        // Equal shares are rounded to paise, so allow a rupee of rounding across everyone.
        if (sum.subtract(total).abs().compareTo(BigDecimal.ONE) > 0) {
            throw new IllegalArgumentException("The shares add up to ₹" + sum.toPlainString() + ", not ₹" + total.toPlainString() + ".");
        }
        if (!creatorIncluded) {
            // Members typed by name only: the creator is whoever is listed first under their own name.
            s.getMembers().get(0).setMemberUserId(user.getId());
            s.getMembers().get(0).setStatus("PAID");
            s.getMembers().get(0).setPaidAt(LocalDateTime.now());
        }
        return view(repo.save(s), user.getId());
    }

    /** A member is linked to an account only when it is a resident of the creator's own society. */
    private Long linkedUser(String rawId, AppUser creator) {
        if (rawId == null || !rawId.trim().matches("\\d{1,18}")) return null;
        Long id = Long.valueOf(rawId.trim());
        if (id.equals(creator.getId())) return id;
        Long community = communityOf(creator);
        return userRepo.findById(id).filter(u -> community != null && community.equals(communityOf(u))).map(AppUser::getId).orElse(null);
    }

    private SplitBill visible(Long splitId, AppUser user) {
        SplitBill s = repo.findById(splitId).orElseThrow(() -> new ResourceNotFoundException("Split", splitId));
        boolean member = s.getMembers().stream().anyMatch(m -> user.getId().equals(m.getMemberUserId()));
        if (!s.getCreatedBy().equals(user.getId()) && !member) throw new ResourceNotFoundException("Split", splitId);
        return s;
    }

    private static SplitBillMember member(SplitBill s, String memberId) {
        return s.getMembers().stream().filter(m -> String.valueOf(m.getId()).equals(memberId)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("That person is not in this split."));
    }

    /** A UPI link paying the creator exactly this person's share. The share stays pending until the creator confirms. */
    @Transactional(readOnly = true)
    public SettleResult paymentLink(Long splitId, AppUser user, SettleRequest req) {
        SplitBill s = visible(splitId, user);
        SplitBillMember m = member(s, req == null ? null : req.member_id());
        boolean creator = s.getCreatedBy().equals(user.getId());
        if (!creator && !user.getId().equals(m.getMemberUserId())) {
            throw new org.springframework.security.access.AccessDeniedException("You can only pay your own share.");
        }
        if (!"PENDING".equals(m.getStatus())) throw new IllegalStateException("This share is already settled.");
        if (s.getPayeeVpa() == null) {
            throw new IllegalStateException(s.getCreatorName() + " has not added a UPI ID to this split. Pay them directly and ask them to mark it received.");
        }
        String ref = "SPL" + s.getId() + "M" + m.getId();
        String upi = UpiQr.payload(s.getPayeeVpa(), s.getCreatorName(), m.getShareAmount(), s.getTitle() + " " + ref);
        String phonePe = upi.replaceFirst("^upi://", "phonepe://");
        return new SettleResult(upi, phonePe, ref, m.getShareAmount().doubleValue());
    }

    @Transactional
    public SplitView markReceived(Long splitId, String memberId, AppUser user) {
        SplitBill s = visible(splitId, user);
        if (!s.getCreatedBy().equals(user.getId())) {
            throw new org.springframework.security.access.AccessDeniedException("Only the person who created the split can mark a share received.");
        }
        SplitBillMember m = member(s, memberId);
        if (!"PAID".equals(m.getStatus())) {
            m.setStatus("PAID");
            m.setPaidAt(LocalDateTime.now());
        }
        return view(repo.save(s), user.getId());
    }

    @Transactional
    public void delete(Long splitId, AppUser user) {
        SplitBill s = visible(splitId, user);
        if (!s.getCreatedBy().equals(user.getId())) {
            throw new org.springframework.security.access.AccessDeniedException("Only the person who created the split can delete it.");
        }
        repo.delete(s);
    }
}
