package com.manacommunity.api.tenancy.controller;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.rbac.service.ErpTenantGuard;
import com.manacommunity.api.tenancy.entity.TenantDocument;
import com.manacommunity.api.tenancy.entity.TenantRecord;
import com.manacommunity.api.tenancy.repository.TenantDocumentRepository;
import com.manacommunity.api.tenancy.repository.TenantRecordRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;

/**
 * Lease manager for Property OS: each current tenant's lease dates, rent, deposit and police verification,
 * with renewal due 30 days before the end date.
 */
@RestController
@RequestMapping("/api/cpos/leases")
@PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','ESTATE_MANAGER','FACILITY_MANAGER','FACILITY_ADMIN','SECRETARY','PRESIDENT','MANAGER')")
@RequiredArgsConstructor
public class LeaseManagerController {

    static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    static final int RENEWAL_WINDOW_DAYS = 30;
    private static final EnumSet<TenantRecord.TenantStatus> CURRENT = EnumSet.of(
            TenantRecord.TenantStatus.ACTIVE, TenantRecord.TenantStatus.KYC_PENDING, TenantRecord.TenantStatus.KYC_IN_REVIEW,
            TenantRecord.TenantStatus.MOVE_OUT_INITIATED, TenantRecord.TenantStatus.MOVE_OUT_IN_PROGRESS);

    private final TenantRecordRepository tenants;
    private final TenantDocumentRepository documents;

    public record Lease(Long id, String unitNumber, String tenantName, String tenantPhone, BigDecimal monthlyRent,
                        BigDecimal depositAmount, LocalDate startDate, LocalDate endDate, Long daysToExpiry,
                        String renewalStatus, boolean policeVerification) {}

    public record LeaseUpdate(BigDecimal monthlyRent, BigDecimal depositAmount, LocalDate startDate, LocalDate endDate) {}

    public record Renewal(Integer months, BigDecimal monthlyRent) {}

    @GetMapping
    @Transactional(readOnly = true)
    public List<Lease> list(@AuthenticationPrincipal UserPrincipal principal) {
        Long communityId = ErpTenantGuard.requireCommunityId(principal);
        return tenants.findAll().stream()
                .filter(t -> communityId.equals(t.getCommunityId()) && t.getStatus() != null && CURRENT.contains(t.getStatus()))
                .map(this::view)
                .sorted(Comparator.comparing(Lease::daysToExpiry, Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
    }

    @PutMapping("/{tenantId}")
    @Transactional
    public Lease update(@PathVariable Long tenantId, @RequestBody LeaseUpdate body, @AuthenticationPrincipal UserPrincipal principal) {
        TenantRecord t = owned(tenantId, principal);
        if (body == null) throw new IllegalArgumentException("Enter the lease details.");
        if (body.monthlyRent() != null) t.setMonthlyRent(amount(body.monthlyRent(), "rent"));
        if (body.depositAmount() != null) t.setDepositAmount(amount(body.depositAmount(), "deposit"));
        LocalDate start = body.startDate() != null ? body.startDate() : t.getLeaseStartDate();
        LocalDate end = body.endDate() != null ? body.endDate() : t.getLeaseEndDate();
        if (start != null && end != null && !end.isAfter(start)) throw new IllegalArgumentException("The lease must end after it starts.");
        t.setLeaseStartDate(start);
        t.setLeaseEndDate(end);
        return view(tenants.save(t));
    }

    /** Extend the lease by whole months from its current end (or from today if it has already ended). */
    @PostMapping("/{tenantId}/renew")
    @Transactional
    public Lease renew(@PathVariable Long tenantId, @RequestBody Renewal body, @AuthenticationPrincipal UserPrincipal principal) {
        TenantRecord t = owned(tenantId, principal);
        int months = body == null || body.months() == null ? 11 : body.months();
        if (months < 1 || months > 60) throw new IllegalArgumentException("Renew for 1 to 60 months.");
        LocalDate today = LocalDate.now(IST);
        LocalDate from = t.getLeaseEndDate() == null || t.getLeaseEndDate().isBefore(today) ? today : t.getLeaseEndDate();
        if (t.getLeaseStartDate() == null) t.setLeaseStartDate(from);
        t.setLeaseEndDate(from.plusMonths(months));
        if (body != null && body.monthlyRent() != null) t.setMonthlyRent(amount(body.monthlyRent(), "rent"));
        return view(tenants.save(t));
    }

    private static BigDecimal amount(BigDecimal v, String what) {
        if (v.signum() < 0 || v.compareTo(new BigDecimal("10000000")) > 0) throw new IllegalArgumentException("Enter a valid " + what + ".");
        return v.setScale(2, RoundingMode.HALF_UP);
    }

    private TenantRecord owned(Long tenantId, UserPrincipal principal) {
        Long communityId = ErpTenantGuard.requireCommunityId(principal);
        TenantRecord t = tenants.findById(tenantId).orElseThrow(() -> new ResourceNotFoundException("Tenant", tenantId));
        if (!Objects.equals(communityId, t.getCommunityId())) throw new ResourceNotFoundException("Tenant", tenantId);
        return t;
    }

    Lease view(TenantRecord t) {
        LocalDate today = LocalDate.now(IST);
        Long days = t.getLeaseEndDate() == null ? null : ChronoUnit.DAYS.between(today, t.getLeaseEndDate());
        String status = days == null ? "ACTIVE" : days < 0 ? "EXPIRED" : days <= RENEWAL_WINDOW_DAYS ? "RENEWAL_DUE" : "ACTIVE";
        boolean police = documents.findByTenantRecordIdAndDocumentType(t.getId(), TenantDocument.DocumentType.POLICE_VERIFICATION)
                .stream().anyMatch(d -> d.getVerificationStatus() == TenantDocument.VerificationStatus.APPROVED);
        String unit = t.getTowerName() == null || t.getTowerName().isBlank() ? t.getFlatNumber() : t.getTowerName() + "-" + t.getFlatNumber();
        return new Lease(t.getId(), unit, t.getTenantName(), t.getTenantPhone(), t.getMonthlyRent(), t.getDepositAmount(),
                t.getLeaseStartDate(), t.getLeaseEndDate(), days, status, police);
    }
}
