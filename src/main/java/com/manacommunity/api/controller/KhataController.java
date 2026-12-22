package com.manacommunity.api.controller;

import com.manacommunity.api.model.KhataEntry;
import com.manacommunity.api.model.KhataEntry.TransactionKind;
import com.manacommunity.api.model.KhataParty;
import com.manacommunity.api.model.KhataParty.KhataType;
import com.manacommunity.api.model.KhataParty.PartyType;
import com.manacommunity.api.repository.KhataEntryRepository;
import com.manacommunity.api.repository.KhataPartyRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/khata")
@RequiredArgsConstructor
public class KhataController {

    private final KhataPartyRepository partyRepo;
    private final KhataEntryRepository entryRepo;
    private final LoggedInUserService loggedInUserService;

    // ── Vendor Khata ──────────────────────────────────────────────────────

    @GetMapping("/vendor/parties")
    public ResponseEntity<List<PartyView>> getVendorParties(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(partyRepo.findByUserIdAndKhataTypeOrderByLastActivityDesc(
                user.getId(), KhataType.VENDOR).stream().map(PartyView::of).toList());
    }

    @PostMapping("/vendor/parties")
    public ResponseEntity<PartyView> addVendorParty(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody AddPartyRequest req) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity() != null ? user.getCommunity().getId() : 0L;
        KhataParty party = KhataParty.builder()
                .user(user)
                .communityId(communityId)
                .name(req.name())
                .phone(req.phone())
                .khataType(KhataType.VENDOR)
                .partyType(partyType(req, PartyType.CUSTOMER))
                .notes(req.notes())
                .build();
        return ResponseEntity.ok(PartyView.of(partyRepo.save(party)));
    }

    @GetMapping("/vendor/stats")
    public ResponseEntity<Map<String, Object>> getVendorStats(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(buildStats(user.getId(), KhataType.VENDOR));
    }

    // ── Personal Khata ────────────────────────────────────────────────────

    @GetMapping("/personal/parties")
    public ResponseEntity<List<PartyView>> getPersonalParties(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(partyRepo.findByUserIdAndKhataTypeOrderByLastActivityDesc(
                user.getId(), KhataType.PERSONAL).stream().map(PartyView::of).toList());
    }

    @PostMapping("/personal/parties")
    public ResponseEntity<PartyView> addPersonalParty(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody AddPartyRequest req) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity() != null ? user.getCommunity().getId() : 0L;
        KhataParty party = KhataParty.builder()
                .user(user)
                .communityId(communityId)
                .name(req.name())
                .phone(req.phone())
                .khataType(KhataType.PERSONAL)
                .partyType(partyType(req, PartyType.FRIEND))
                .notes(req.notes())
                .build();
        return ResponseEntity.ok(PartyView.of(partyRepo.save(party)));
    }

    @GetMapping("/personal/stats")
    public ResponseEntity<Map<String, Object>> getPersonalStats(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(buildStats(user.getId(), KhataType.PERSONAL));
    }

    // ── Entries (shared) ──────────────────────────────────────────────────

    @GetMapping("/parties/{partyId}/entries")
    public ResponseEntity<List<EntryView>> getEntries(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long partyId) {
        AppUser user = loggedInUserService.resolve(principal);
        owned(partyId, user);
        return ResponseEntity.ok(entryRepo.findByPartyIdOrderByEntryDateDescCreatedAtDesc(partyId)
                .stream().map(e -> EntryView.of(e, partyId)).toList());
    }

    @GetMapping("/parties/{partyId}")
    public ResponseEntity<PartyView> getParty(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long partyId) {
        return ResponseEntity.ok(PartyView.of(owned(partyId, loggedInUserService.resolve(principal))));
    }

    @PostMapping("/parties/{partyId}/entries")
    public ResponseEntity<EntryView> addEntry(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long partyId,
            @RequestBody AddEntryRequest req) {
        AppUser user = loggedInUserService.resolve(principal);
        KhataParty party = owned(partyId, user);

        if (req.amount() <= 0) throw new IllegalArgumentException("Amount must be more than zero.");
        TransactionKind kind;
        try {
            kind = TransactionKind.valueOf(String.valueOf(req.kind()).toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Entry must be GAVE or GOT.");
        }
        KhataEntry entry = KhataEntry.builder()
                .party(party)
                .kind(kind)
                .amount(BigDecimal.valueOf(req.amount()))
                .note(req.note())
                .entryDate(req.date() != null ? LocalDate.parse(req.date()) : LocalDate.now())
                .build();
        entryRepo.save(entry);

        // Update party balance and totals
        BigDecimal amt = entry.getAmount();
        if (entry.getKind() == TransactionKind.GAVE) {
            party.setBalance(party.getBalance().add(amt));
            party.setTotalGave(party.getTotalGave().add(amt));
        } else {
            party.setBalance(party.getBalance().subtract(amt));
            party.setTotalGot(party.getTotalGot().add(amt));
        }
        party.setLastActivity(LocalDateTime.now());
        partyRepo.save(party);
        return ResponseEntity.ok(EntryView.of(entry, partyId));
    }

    @PostMapping("/parties/{partyId}/remind")
    public ResponseEntity<Map<String, Object>> sendReminder(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long partyId) {
        AppUser user = loggedInUserService.resolve(principal);
        KhataParty party = owned(partyId, user);
        return ResponseEntity.ok(Map.of(
                "success", true,
                "phone", party.getPhone() != null ? party.getPhone() : "",
                "name", party.getName(),
                "balance", party.getBalance()
        ));
    }

    // ── Helpers ───────────────────────────────────────────────────────────

    private Map<String, Object> buildStats(Long userId, KhataType type) {
        BigDecimal receivable = partyRepo.sumReceivable(userId, type);
        BigDecimal payable = partyRepo.sumPayable(userId, type);
        long parties = partyRepo.countWithBalance(userId, type);
        return Map.of(
                "totalReceivable", receivable,
                "totalPayable", payable,
                "netBalance", receivable.subtract(payable),
                "partiesWithBalance", parties
        );
    }

    // ── Request records ───────────────────────────────────────────────────

    /** {@code type} is accepted too, as older app builds send it. */
    record AddPartyRequest(String name, String phone, String partyType, String type, String notes) {}

    private KhataParty owned(Long partyId, AppUser user) {
        return partyRepo.findByIdAndUserId(partyId, user.getId())
                .orElseThrow(() -> new com.manacommunity.api.exception.ResourceNotFoundException("Party not found: " + partyId));
    }

    private static PartyType partyType(AddPartyRequest req, PartyType fallback) {
        String raw = req.partyType() != null ? req.partyType() : req.type();
        if (raw == null || raw.isBlank()) return fallback;
        try {
            return PartyType.valueOf(raw.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Party type must be CUSTOMER, SUPPLIER, FRIEND or FAMILY.");
        }
    }

    /** A party as its owner sees it; never carries the owner's account. */
    public record PartyView(Long id, String name, String phone, String type, String khataType, BigDecimal balance,
                            BigDecimal totalGave, BigDecimal totalGot, String notes, LocalDateTime lastActivity) {
        static PartyView of(KhataParty p) {
            return new PartyView(p.getId(), p.getName(), p.getPhone(),
                    p.getPartyType() != null ? p.getPartyType().name() : null,
                    p.getKhataType() != null ? p.getKhataType().name() : null,
                    p.getBalance(), p.getTotalGave(), p.getTotalGot(), p.getNotes(), p.getLastActivity());
        }
    }

    public record EntryView(Long id, Long partyId, String kind, BigDecimal amount, String note, LocalDate date,
                            boolean hasReceipt, boolean reminderSent) {
        static EntryView of(KhataEntry e, Long partyId) {
            return new EntryView(e.getId(), partyId, e.getKind() != null ? e.getKind().name() : null, e.getAmount(),
                    e.getNote(), e.getEntryDate(), Boolean.TRUE.equals(e.getHasReceipt()), Boolean.TRUE.equals(e.getReminderSent()));
        }
    }

    record AddEntryRequest(String kind, double amount, String note, String date) {}
}
