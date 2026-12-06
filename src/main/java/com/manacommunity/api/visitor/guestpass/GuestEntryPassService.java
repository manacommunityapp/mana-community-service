package com.manacommunity.api.visitor.guestpass;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.security.CommunityStaff;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.List;

@Service
@RequiredArgsConstructor
public class GuestEntryPassService {

    private static final String CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    private final GuestEntryPassRepository passes;
    private final GuestEntryScanRepository scans;
    private final AppUserRepository users;
    private final SecureRandom random = new SecureRandom();

    /** For a recurring invite, maxEntries is the number of entries allowed each day. */
    public record CreateRequest(Long residentId, String guestName, String guestPhone, String validFrom,
                                String validUntil, Integer maxEntries, String purpose, Boolean recurring) {
        public CreateRequest(Long residentId, String guestName, String guestPhone, String validFrom,
                             String validUntil, Integer maxEntries, String purpose) {
            this(residentId, guestName, guestPhone, validFrom, validUntil, maxEntries, purpose, false);
        }
    }

    @Transactional(readOnly = true)
    public List<GuestEntryPass> list(AppUser user) {
        Long communityId = CommunityStaff.communityOf(user);
        return CommunityStaff.is(user)
                ? passes.findByCommunityIdOrderByCreatedAtDesc(communityId)
                : passes.findByCommunityIdAndResidentIdOrderByCreatedAtDesc(communityId, user.getId());
    }

    @Transactional
    public GuestEntryPass create(AppUser user, CreateRequest request) {
        Long communityId = CommunityStaff.communityOf(user);
        if (request.guestName() == null || request.guestName().isBlank()) {
            throw new InvalidInputException("Guest name is required.");
        }
        LocalDateTime from = parse(request.validFrom(), false);
        LocalDateTime until = parse(request.validUntil(), true);
        if (!until.isAfter(from)) {
            throw new InvalidInputException("The pass must end after it starts.");
        }
        AppUser host = user;
        // Only staff may raise a pass in another resident's name.
        if (request.residentId() != null && !request.residentId().equals(user.getId())) {
            CommunityStaff.require(user);
            host = users.findById(request.residentId())
                    .filter(u -> u.getCommunity() != null && communityId.equals(u.getCommunity().getId()))
                    .orElseThrow(() -> new ResourceNotFoundException("Resident", request.residentId()));
        }
        boolean recurring = Boolean.TRUE.equals(request.recurring());
        return passes.save(GuestEntryPass.builder()
                .recurring(recurring)
                .dailySeed(recurring ? newSeed() : null)
                .communityId(communityId)
                .residentId(host.getId())
                .residentName(host.getFullName())
                .flatNumber(host.getFlatNo())
                .guestName(request.guestName().trim())
                .guestPhone(request.guestPhone())
                .validFrom(from)
                .validUntil(until)
                .maxEntries(request.maxEntries() == null || request.maxEntries() < 1 ? 1 : request.maxEntries())
                .usedEntries(0)
                .purpose(request.purpose())
                .passCode(newCode())
                .status("ACTIVE")
                .createdAt(LocalDateTime.now())
                .build());
    }

    @Transactional
    public void revoke(AppUser user, Long id) {
        GuestEntryPass pass = own(user, id);
        pass.setStatus("REVOKED");
        passes.save(pass);
    }

    @Transactional(readOnly = true)
    public List<GuestEntryScan> scanLog(AppUser user, Long id) {
        return scans.findByPassIdOrderByScannedAtDesc(own(user, id).getId());
    }

    /** The code a recurring invite needs today; null for an ordinary pass. */
    public String todayCode(GuestEntryPass pass, LocalDate day) {
        return pass.isRecurring() && pass.getDailySeed() != null ? DailyCode.of(pass.getDailySeed(), day) : null;
    }

    /** Admits a guest if the pass is live, then counts the entry. A six-digit code is a recurring invite's code for today. */
    @Transactional
    public GuestEntryPass admit(AppUser guard, String passCode, String gate, LocalDateTime now) {
        CommunityStaff.require(guard);
        Long communityId = CommunityStaff.communityOf(guard);
        String code = passCode == null ? "" : passCode.trim().toUpperCase();
        GuestEntryPass pass = code.matches("[0-9]{6}") ? recurringFor(communityId, code, now) : byPassCode(communityId, code);
        if (!"ACTIVE".equals(pass.getStatus())) {
            throw new InvalidInputException("This pass is " + pass.getStatus().toLowerCase() + ".");
        }
        if (now.isBefore(pass.getValidFrom()) || now.isAfter(pass.getValidUntil())) {
            throw new InvalidInputException("This pass is not valid at this time.");
        }
        if (pass.isRecurring()) {
            LocalDate day = now.toLocalDate();
            long today = scans.countByPassIdAndScannedAtBetween(pass.getId(), day.atStartOfDay(), day.plusDays(1).atStartOfDay());
            if (today >= pass.getMaxEntries()) {
                throw new InvalidInputException("The entries allowed today on this invite are used up.");
            }
            pass.setUsedEntries(pass.getUsedEntries() + 1);
        } else {
            pass.setUsedEntries(pass.getUsedEntries() + 1);
            if (pass.getUsedEntries() >= pass.getMaxEntries()) {
                pass.setStatus("USED");
            }
        }
        scans.save(GuestEntryScan.builder()
                .passId(pass.getId()).scannedAt(now).scannedBy(guard.getFullName()).gate(gate).build());
        return passes.save(pass);
    }

    private GuestEntryPass byPassCode(Long communityId, String code) {
        GuestEntryPass pass = passes.findByCommunityIdAndPassCode(communityId, code)
                .orElseThrow(() -> new InvalidInputException("No guest pass with this code."));
        if (pass.isRecurring()) {
            throw new InvalidInputException("This is a recurring invite. Ask the guest for today's six-digit code.");
        }
        return pass;
    }

    private GuestEntryPass recurringFor(Long communityId, String code, LocalDateTime now) {
        List<GuestEntryPass> matches = passes.findByCommunityIdAndRecurringTrueAndStatus(communityId, "ACTIVE").stream()
                .filter(p -> p.getDailySeed() != null && !now.isBefore(p.getValidFrom()) && !now.isAfter(p.getValidUntil()))
                .filter(p -> DailyCode.of(p.getDailySeed(), now.toLocalDate()).equals(code))
                .toList();
        if (matches.isEmpty()) {
            throw new InvalidInputException("No guest pass with this code.");
        }
        if (matches.size() > 1) {
            throw new InvalidInputException("More than one invite has this code today. Ask the resident to create a new invite.");
        }
        return matches.get(0);
    }

    private String newSeed() {
        byte[] bytes = new byte[24];
        random.nextBytes(bytes);
        return java.util.HexFormat.of().formatHex(bytes);
    }

    private GuestEntryPass own(AppUser user, Long id) {
        Long communityId = CommunityStaff.communityOf(user);
        return passes.findById(id)
                .filter(p -> communityId.equals(p.getCommunityId()))
                .filter(p -> CommunityStaff.is(user) || p.getResidentId().equals(user.getId()))
                .orElseThrow(() -> new ResourceNotFoundException("GuestPass", id));
    }

    private String newCode() {
        StringBuilder code = new StringBuilder();
        for (int i = 0; i < 8; i++) {
            code.append(CODE_ALPHABET.charAt(random.nextInt(CODE_ALPHABET.length())));
        }
        return code.toString();
    }

    /** Accepts a date, a local date-time or an offset date-time. A bare end date lasts the whole day. */
    static LocalDateTime parse(String value, boolean endOfDay) {
        if (value == null || value.isBlank()) {
            throw new InvalidInputException("Both start and end of the pass are required.");
        }
        String v = value.trim();
        try {
            if (v.length() == 10) {
                LocalDate date = LocalDate.parse(v);
                return endOfDay ? date.atTime(23, 59, 59) : date.atStartOfDay();
            }
            if (v.endsWith("Z") || v.matches(".*[+-][0-9]{2}:[0-9]{2}$")) {
                return OffsetDateTime.parse(v).atZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime();
            }
            return LocalDateTime.parse(v);
        } catch (DateTimeParseException e) {
            throw new InvalidInputException("Unrecognised date: " + value);
        }
    }
}
