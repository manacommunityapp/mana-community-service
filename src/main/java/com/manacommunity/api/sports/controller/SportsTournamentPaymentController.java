package com.manacommunity.api.sports.controller;

import com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand;
import com.manacommunity.api.cfbos.accounting.event.FinancialPostingEvent;
import com.manacommunity.api.cfbos.shared.enums.SourceModule;
import com.manacommunity.api.service.PermissionCheckService;
import com.manacommunity.api.sports.model.SportsTournament;
import com.manacommunity.api.sports.model.SportsTournamentPlayerPayment;
import com.manacommunity.api.sports.repository.SportsTournamentPlayerPaymentRepository;
import com.manacommunity.api.sports.repository.SportsTournamentRepository;
import com.manacommunity.api.user.model.FamilyMember;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.repository.FamilyMemberRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.ResponseEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Locale;

import static com.manacommunity.api.constants.permissions.SportsPermissions.*;

@Slf4j
@RestController
@RequestMapping({"/api/sports/tournaments", "/api/tournaments"})
@RequiredArgsConstructor
public class SportsTournamentPaymentController {

    private static final String[] VIEW_PAYMENT_PERMISSIONS = {VIEW_EVENT_REGISTRATIONS, VIEW_SPORTS_MAIN};

    private final SportsTournamentPlayerPaymentRepository paymentRepo;
    private final SportsTournamentRepository tournamentRepo;
    private final AppUserRepository userRepo;
    private final FamilyMemberRepository familyMemberRepo;
    private final PermissionCheckService permissionCheckService;

    @Autowired(required = false)
    private ApplicationEventPublisher eventPublisher;

    @GetMapping("/{tournamentId}/other-contacts")
    public ResponseEntity<Map<String, Object>> getOtherContacts(@PathVariable Long tournamentId,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_PAYMENT_PERMISSIONS);
        SportsTournament tournament = findTournament(tournamentId, principal);
        return ResponseEntity.ok(Map.of(
                "tournamentId", tournamentId,
                "otherContacts", tournament.getOtherContacts() != null ? tournament.getOtherContacts() : "[]"
        ));
    }

    @PutMapping("/{tournamentId}/other-contacts")
    @Transactional
    public ResponseEntity<Map<String, Object>> updateOtherContacts(
            @PathVariable Long tournamentId,
            @Valid @RequestBody OtherContactsRequest body,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, CREATE_EDIT_SPORTS_MAIN, CREATE_EDIT_EVENT_REGISTRATIONS);
        SportsTournament tournament = findTournament(tournamentId, principal);
        String otherContacts = body.otherContacts();
        tournament.setOtherContacts(otherContacts);
        tournamentRepo.save(tournament);
        log.info("Updated otherContacts for tournamentId={} by user={}", tournamentId,
                principal != null ? principal.getUsername() : "anonymous");
        return ResponseEntity.ok(Map.of(
                "tournamentId", tournamentId,
                "otherContacts", otherContacts
        ));
    }

    @GetMapping("/{tournamentId}/payments")
    public ResponseEntity<Page<SportsTournamentPlayerPaymentResponse>> getPayments(
            @PathVariable Long tournamentId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_EVENT_REGISTRATIONS);
        findTournament(tournamentId, principal);
        return ResponseEntity.ok(paymentRepo.findByTournamentId(tournamentId, boundedPage(page, size))
                .map(this::toResponse));
    }

    // Admin manual override — bypasses gateway lifecycle.
    // For gateway-initiated payments use POST /api/payments/orders (UnifiedPaymentOrderController).
    @PostMapping("/{tournamentId}/payments/mark-paid")
    @Transactional
    public ResponseEntity<SportsTournamentPlayerPaymentResponse> markPaid(
            @PathVariable Long tournamentId,
            @Valid @RequestBody SportsTournamentPlayerPaymentRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, CREATE_EDIT_EVENT_REGISTRATIONS);

        SportsTournament tournament = findTournament(tournamentId, principal);

        SportsTournamentPlayerPayment payment = paymentRepo.findByTournamentIdAndPlayerKey(tournamentId, req.getPlayerKey())
                .orElseGet(() -> SportsTournamentPlayerPayment.builder()
                        .tournament(tournament)
                        .playerKey(req.getPlayerKey())
                        .build());

        payment.setPlayerName(req.getPlayerName());
        payment.setFlatNumber(com.manacommunity.api.sports.util.SportsFormatUtils.formatBlockAndFlat(null, req.getFlatNumber()));
        payment.setPhone(req.getPhone());
        payment.setEmail(req.getEmail());
        SportsTournamentPlayerPayment.PaymentStatus paymentStatus = parsePaymentStatus(req.getPaymentStatus());
        validateManualPayment(req, paymentStatus);
        payment.setAmount(req.getAmount() != null ? req.getAmount() : BigDecimal.ZERO);
        payment.setPaymentStatus(paymentStatus);
        payment.setPaymentMode(parsePaymentMode(req.getPaymentMode()));
        payment.setTransactionRef(req.getTransactionRef());
        payment.setNotes(req.getNotes());
        payment.setCollectedByName(req.getCollectedByName());
        payment.setCollectedByContact(req.getCollectedByContact());
        payment.setPaidAt(paymentStatus == SportsTournamentPlayerPayment.PaymentStatus.PAID ? LocalDateTime.now() : null);

        if (req.getUserId() != null) {
            AppUser user = userRepo.findById(req.getUserId())
                    .filter(candidate -> tournament.getCommunity() != null
                            && tournament.getCommunity().getId().equals(candidate.getCommunity() != null ? candidate.getCommunity().getId() : null))
                    .orElseThrow(() -> new IllegalArgumentException("Payment resident is not part of this tournament community"));
            payment.setUser(user);
        }
        if (req.getFamilyMemberId() != null) {
            FamilyMember familyMember = familyMemberRepo.findById(req.getFamilyMemberId())
                    .filter(candidate -> tournament.getCommunity() != null
                            && tournament.getCommunity().getId().equals(candidate.getCommunity() != null ? candidate.getCommunity().getId() : null)
                            && (req.getUserId() == null || (candidate.getUser() != null && req.getUserId().equals(candidate.getUser().getId()))))
                    .orElseThrow(() -> new IllegalArgumentException("Family member is not part of this tournament community or resident"));
            payment.setFamilyMember(familyMember);
            if (payment.getUser() == null && familyMember.getUser() != null) payment.setUser(familyMember.getUser());
        }

        // Audit: record who clicked Mark as Paid
        if (principal != null && principal.getId() != null) {
            userRepo.findById(principal.getId()).ifPresent(admin -> {
                payment.setMarkedByUser(admin);
                payment.setMarkedByUserName(admin.getFullName() != null && !admin.getFullName().isBlank() ? admin.getFullName() : admin.getUsername());
            });
        }
        SportsTournamentPlayerPayment saved = paymentRepo.save(payment);
        if (eventPublisher != null && saved.getId() != null
                && saved.getPaymentStatus() == SportsTournamentPlayerPayment.PaymentStatus.PAID
                && saved.getAmount() != null && saved.getAmount().signum() > 0
                && tournament.getCommunity() != null) {
            eventPublisher.publishEvent(new FinancialPostingEvent(FinancialPostingCommand.builder()
                    .communityId(tournament.getCommunity().getId())
                    .sourceModule(SourceModule.SPORTS)
                    .sourceDocumentType("SPORTS_TOURNAMENT_PAYMENT")
                    .sourceDocumentId(saved.getId())
                    .postingType(FinancialPostingCommand.PostingType.PAYMENT_CAPTURED)
                    .paymentChannel(saved.getPaymentMode() == SportsTournamentPlayerPayment.PaymentMode.CASH
                            ? FinancialPostingCommand.PaymentChannel.CASH
                            : FinancialPostingCommand.PaymentChannel.BANK)
                    .baseAmount(saved.getAmount())
                    .entryDate(java.time.LocalDate.now())
                    .narration("Tournament payment: " + tournament.getName() + " (" + saved.getPlayerName() + ")")
                    .build()));
        }
        log.info("Recorded payment for tournamentId={} playerKey={} markedBy={}", tournamentId, saved.getPlayerKey(), saved.getMarkedByUserName());
        return ResponseEntity.ok(toResponse(saved));
    }

    @PostMapping("/{tournamentId}/payments/mark-unpaid")
    @Transactional
    public ResponseEntity<Void> markUnpaid(
            @PathVariable Long tournamentId,
            @RequestParam(required = false) String playerKey,
            @RequestBody(required = false) SportsTournamentPlayerPaymentRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, DELETE_EVENT_REGISTRATIONS, CREATE_EDIT_EVENT_REGISTRATIONS);

        findTournament(tournamentId, principal);
        String key = playerKey != null && !playerKey.isBlank()
                ? playerKey
                : (req != null ? req.getPlayerKey() : null);

        if (key != null) {
            paymentRepo.findByTournamentIdAndPlayerKey(tournamentId, key).ifPresent(p -> {
                p.setPaymentStatus(SportsTournamentPlayerPayment.PaymentStatus.VOIDED);
                p.setVoidedAt(LocalDateTime.now());
                paymentRepo.save(p);
                log.info("Voided payment for tournamentId={} playerKey={}", tournamentId, key);
            });
        }
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{tournamentId}/payments/{playerKey}")
    @Transactional
    public ResponseEntity<Void> deletePayment(
            @PathVariable Long tournamentId,
            @PathVariable String playerKey,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, DELETE_EVENT_REGISTRATIONS, CREATE_EDIT_EVENT_REGISTRATIONS);

        findTournament(tournamentId, principal);
        paymentRepo.findByTournamentIdAndPlayerKey(tournamentId, playerKey).ifPresent(p -> {
            p.setPaymentStatus(SportsTournamentPlayerPayment.PaymentStatus.VOIDED);
            p.setVoidedAt(LocalDateTime.now());
            paymentRepo.save(p);
            log.info("Voided payment for tournamentId={} playerKey={}", tournamentId, playerKey);
        });
        return ResponseEntity.noContent().build();
    }

    /**
     * Parses the payment status. Never defaults to PAID: an absent value means the
     * money has not been collected yet (UNPAID), and an unrecognised value is a bad
     * request (HTTP 400) rather than a silently recorded payment.
     */
    private SportsTournamentPlayerPayment.PaymentStatus parsePaymentStatus(String s) {
        if (s == null || s.isBlank()) {
            return SportsTournamentPlayerPayment.PaymentStatus.UNPAID;
        }
        try {
            return SportsTournamentPlayerPayment.PaymentStatus.valueOf(s.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Unknown paymentStatus '" + s + "'. Allowed values: "
                    + java.util.Arrays.toString(SportsTournamentPlayerPayment.PaymentStatus.values()));
        }
    }

    /** Parses the payment mode; an unrecognised value is rejected, never defaulted. */
    private SportsTournamentPlayerPayment.PaymentMode parsePaymentMode(String s) {
        if (s == null || s.isBlank()) {
            return null;
        }
        try {
            return SportsTournamentPlayerPayment.PaymentMode.valueOf(s.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Unknown paymentMode '" + s + "'. Allowed values: "
                    + java.util.Arrays.toString(SportsTournamentPlayerPayment.PaymentMode.values()));
        }
    }

    private SportsTournamentPlayerPaymentResponse toResponse(SportsTournamentPlayerPayment p) {
        return SportsTournamentPlayerPaymentResponse.builder()
                .id(p.getId())
                .tournamentId(p.getTournament() != null ? p.getTournament().getId() : null)
                .playerKey(p.getPlayerKey())
                .userId(p.getUser() != null ? p.getUser().getId() : null)
                .familyMemberId(p.getFamilyMember() != null ? p.getFamilyMember().getId() : null)
                .playerName(p.getPlayerName())
                .flatNumber(com.manacommunity.api.sports.util.SportsFormatUtils.formatBlockAndFlat(null, p.getFlatNumber()))
                .phone(p.getPhone())
                .email(p.getEmail())
                .paymentStatus(p.getPaymentStatus() != null ? p.getPaymentStatus().name() : "UNPAID")
                .amount(p.getAmount())
                .paymentMode(p.getPaymentMode() != null ? p.getPaymentMode().name() : null)
                .transactionRef(p.getTransactionRef())
                .notes(p.getNotes())
                .collectedByName(p.getCollectedByName())
                .collectedByContact(p.getCollectedByContact())
                .markedByUserId(p.getMarkedByUser() != null ? p.getMarkedByUser().getId() : null)
                .markedByUserName(p.getMarkedByUserName())
                .paidAt(p.getPaidAt() != null ? p.getPaidAt().toString() : null)
                .createdAt(p.getCreatedAt() != null ? p.getCreatedAt().toString() : null)
                .build();
    }

    private SportsTournament findTournament(Long tournamentId, UserPrincipal principal) {
        Long communityId = principal != null ? principal.getCommunityId() : null;
        if (communityId == null) {
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST,
                    "Community context is required");
        }
        return tournamentRepo.findByIdAndCommunityId(tournamentId, communityId)
                .orElseThrow(() -> new org.springframework.web.server.ResponseStatusException(
                        org.springframework.http.HttpStatus.NOT_FOUND, "Tournament not found"));
    }

    private static PageRequest boundedPage(int page, int size) {
        if (page < 0 || size < 1) {
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST,
                    "page must be non-negative and size must be positive");
        }
        return PageRequest.of(page, Math.min(size, 100), Sort.by(Sort.Direction.DESC, "createdAt"));
    }

    private void validateManualPayment(SportsTournamentPlayerPaymentRequest request,
                                       SportsTournamentPlayerPayment.PaymentStatus status) {
        if (status != SportsTournamentPlayerPayment.PaymentStatus.PAID
                && status != SportsTournamentPlayerPayment.PaymentStatus.UNPAID
                && status != SportsTournamentPlayerPayment.PaymentStatus.WAIVED) {
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST,
                    "Manual payment records may only be PAID, UNPAID, or WAIVED");
        }
        if (status == SportsTournamentPlayerPayment.PaymentStatus.PAID) {
            if (request.getAmount() == null || request.getAmount().signum() <= 0) {
                throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST,
                        "A paid record requires a positive amount");
            }
            SportsTournamentPlayerPayment.PaymentMode mode = parsePaymentMode(request.getPaymentMode());
            if (mode == null || mode == SportsTournamentPlayerPayment.PaymentMode.WAIVED) {
                throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST,
                        "A paid record requires a non-waived payment mode");
            }
            if (mode == SportsTournamentPlayerPayment.PaymentMode.CASH
                    && (request.getCollectedByName() == null || request.getCollectedByName().isBlank())) {
                throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST,
                        "Cash payments require the collector name");
            }
            if (mode != SportsTournamentPlayerPayment.PaymentMode.CASH
                    && (request.getTransactionRef() == null || request.getTransactionRef().isBlank())) {
                throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST,
                        "Non-cash payments require a transaction reference");
            }
        } else if (status == SportsTournamentPlayerPayment.PaymentStatus.WAIVED) {
            if (request.getAmount() != null && request.getAmount().signum() != 0) {
                throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST,
                        "Waived payments must have a zero amount");
            }
            request.setPaymentMode(SportsTournamentPlayerPayment.PaymentMode.WAIVED.name());
        }
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SportsTournamentPlayerPaymentRequest {
        @NotBlank @Size(max = 100)
        private String playerKey;
        private Long userId;
        private Long familyMemberId;
        @NotBlank @Size(max = 150)
        private String playerName;
        @Size(max = 50)
        private String flatNumber;
        @Size(max = 50)
        private String phone;
        @Email @Size(max = 150)
        private String email;
        @DecimalMin("0.00")
        private BigDecimal amount;
        @Size(max = 30)
        private String paymentStatus;
        @Size(max = 30)
        private String paymentMode;
        @Size(max = 100)
        private String transactionRef;
        @Size(max = 500)
        private String notes;
        @Size(max = 150)
        private String collectedByName;
        @Size(max = 150)
        private String collectedByContact;
    }

    public record OtherContactsRequest(@NotBlank @Size(max = 10000) String otherContacts) {}

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SportsTournamentPlayerPaymentResponse {
        private Long id;
        private Long tournamentId;
        private String playerKey;
        private Long userId;
        private Long familyMemberId;
        private String playerName;
        private String flatNumber;
        private String phone;
        private String email;
        private String paymentStatus;
        private BigDecimal amount;
        private String paymentMode;
        private String transactionRef;
        private String notes;
        private String collectedByName;
        private String collectedByContact;
        private Long markedByUserId;
        private String markedByUserName;
        private String paidAt;
        private String createdAt;
    }
}
