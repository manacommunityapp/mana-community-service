package com.manacommunity.api.community.join;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.repository.UserSocietyRoleRepository;
import com.manacommunity.api.service.SocietyRoleSwitchService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * A resident asks to join a society with its invite code; that society's admin approves or rejects.
 * Approval adds a RESIDENT role in the society. Until then the person sees nothing of the society.
 */
@Service
@RequiredArgsConstructor
public class CommunityJoinService {

    private final CommunityJoinRequestRepository requests;
    private final CommunityRepository communities;
    private final UserSocietyRoleRepository societyRoles;
    private final SocietyRoleSwitchService roleService;
    private final AppUserRepository users;

    public record RequestView(Long id, Long communityId, String communityName, Long userId, String userName, String flatNo,
                              String block, String note, String status, String reason, LocalDateTime createdAt) {}

    public record JoinRequest(String inviteCode, String flatNo, String block, String note) {}

    private static String clean(String s, int max) {
        if (s == null || s.isBlank()) return null;
        String t = s.trim();
        return t.length() > max ? t.substring(0, max) : t;
    }

    boolean isMember(AppUser user, Long communityId) {
        if (user.getCommunity() != null && Objects.equals(user.getCommunity().getId(), communityId)) return true;
        return societyRoles.findByUserIdAndActiveTrue(user.getId()).stream()
                .anyMatch(r -> r.getCommunity() != null && Objects.equals(r.getCommunity().getId(), communityId));
    }

    @Transactional
    public RequestView request(AppUser user, JoinRequest req) {
        String code = req == null ? null : clean(req.inviteCode(), 40);
        if (code == null) throw new IllegalArgumentException("Enter the society's invite code.");
        Community c = communities.findByInviteCode(code)
                .or(() -> communities.findByInviteCode(code.toUpperCase(Locale.ROOT)))
                .orElseThrow(() -> new IllegalArgumentException("No society has that invite code. Check it with your society office."));
        if (isMember(user, c.getId())) throw new IllegalStateException("You are already a member of " + c.getName() + ".");
        String flat = clean(req.flatNo(), 30);
        if (flat == null) throw new IllegalArgumentException("Enter your flat number so the office can confirm you.");
        var existing = requests.findByCommunityIdAndUserIdAndStatus(c.getId(), user.getId(), "PENDING");
        if (existing.isPresent()) return view(existing.get(), c, user);
        try {
            CommunityJoinRequest saved = requests.saveAndFlush(CommunityJoinRequest.builder()
                    .communityId(c.getId()).userId(user.getId()).flatNo(flat).block(clean(req.block(), 30))
                    .note(clean(req.note(), 300)).build());
            return view(saved, c, user);
        } catch (DataIntegrityViolationException e) {
            throw new IllegalStateException("Your request is already waiting for approval.");
        }
    }

    @Transactional(readOnly = true)
    public List<RequestView> mine(AppUser user) {
        return requests.findTop20ByUserIdOrderByCreatedAtDesc(user.getId()).stream()
                .map(r -> view(r, communities.findById(r.getCommunityId()).orElse(null), user)).toList();
    }

    @Transactional
    public void withdraw(AppUser user, Long requestId) {
        CommunityJoinRequest r = requests.findById(requestId)
                .filter(x -> x.getUserId().equals(user.getId()))
                .orElseThrow(() -> new ResourceNotFoundException("Join request", requestId));
        if (!"PENDING".equals(r.getStatus())) throw new IllegalStateException("This request has already been answered.");
        r.setStatus("WITHDRAWN");
        r.setDecidedAt(LocalDateTime.now());
        requests.save(r);
    }

    // ── society admin ──

    @Transactional(readOnly = true)
    public List<RequestView> pending(Long adminCommunityId) {
        Community c = communities.findById(adminCommunityId).orElse(null);
        return requests.findByCommunityIdAndStatusOrderByCreatedAtAsc(adminCommunityId, "PENDING").stream()
                .map(r -> view(r, c, users.findById(r.getUserId()).orElse(null))).toList();
    }

    private CommunityJoinRequest pendingIn(Long adminCommunityId, Long requestId) {
        CommunityJoinRequest r = requests.findById(requestId)
                .filter(x -> Objects.equals(x.getCommunityId(), adminCommunityId))
                .orElseThrow(() -> new ResourceNotFoundException("Join request", requestId));
        if (!"PENDING".equals(r.getStatus())) throw new IllegalStateException("This request has already been answered.");
        return r;
    }

    @Transactional
    public RequestView approve(AppUser admin, Long adminCommunityId, Long requestId) {
        CommunityJoinRequest r = pendingIn(adminCommunityId, requestId);
        AppUser joiner = users.findById(r.getUserId()).orElseThrow(() -> new ResourceNotFoundException("User", r.getUserId()));
        if (!isMember(joiner, adminCommunityId)) {
            String flat = r.getBlock() == null ? r.getFlatNo() : r.getBlock() + "-" + r.getFlatNo();
            roleService.addSocietyRole(joiner.getId(), adminCommunityId, "RESIDENT", flat);
        }
        r.setStatus("APPROVED");
        r.setDecidedBy(admin.getId());
        r.setDecidedAt(LocalDateTime.now());
        return view(requests.save(r), communities.findById(adminCommunityId).orElse(null), joiner);
    }

    @Transactional
    public RequestView reject(AppUser admin, Long adminCommunityId, Long requestId, String reason) {
        CommunityJoinRequest r = pendingIn(adminCommunityId, requestId);
        String why = clean(reason, 300);
        if (why == null) throw new IllegalArgumentException("Give a reason, so the person knows what to do next.");
        r.setStatus("REJECTED");
        r.setReason(why);
        r.setDecidedBy(admin.getId());
        r.setDecidedAt(LocalDateTime.now());
        return view(requests.save(r), communities.findById(adminCommunityId).orElse(null), users.findById(r.getUserId()).orElse(null));
    }

    static void requireAdmin(AppUser user) {
        if (!(user.hasRole("ADMIN") || user.hasRole("COMMUNITY_ADMIN") || user.hasRole("SUPER_ADMIN"))) {
            throw new AccessDeniedException("Only the society's admin can answer join requests.");
        }
    }

    private static RequestView view(CommunityJoinRequest r, Community c, AppUser u) {
        return new RequestView(r.getId(), r.getCommunityId(), c == null ? null : c.getName(), r.getUserId(),
                u == null ? null : u.getFullName(), r.getFlatNo(), r.getBlock(), r.getNote(), r.getStatus(), r.getReason(), r.getCreatedAt());
    }
}
