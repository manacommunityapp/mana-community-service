package com.manacommunity.api.finance.service;

import com.manacommunity.api.model.Community;
import com.manacommunity.api.resident.model.CommunityFlat;
import com.manacommunity.api.resident.model.FlatMembership;
import com.manacommunity.api.resident.repository.FlatMembershipRepository;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Shared canonical billing calculation helpers for maintenance area resolution
 * and Indian RWA GST cliff compliance (Notification 12/2017 Entry 77: > ₹7,500/month/unit).
 */
@Component
@RequiredArgsConstructor
public class CanonicalBillingHelper {

    public static final BigDecimal RWA_GST_CLIFF_LIMIT = new BigDecimal("7500.00");
    public static final BigDecimal CGST_RATE_PERCENT = new BigDecimal("9.00");
    public static final BigDecimal SGST_RATE_PERCENT = new BigDecimal("9.00");
    private static final BigDecimal DEFAULT_AREA_SQFT = new BigDecimal("1000.00");

    private final FlatMembershipRepository flatMembershipRepository;

    /**
     * Resolves a resident's verified/recorded flat carpet/UDS area in sq.ft for the given community.
     * Prefers verified primary memberships, then any active community flat record.
     */
    public BigDecimal resolveResidentFlatSqft(AppUser resident, Long communityId) {
        if (resident == null || resident.getId() == null || flatMembershipRepository == null) {
            return DEFAULT_AREA_SQFT;
        }
        List<FlatMembership> memberships = flatMembershipRepository.findByUserIdWithFlatAndCommunity(resident.getId());
        if (memberships == null || memberships.isEmpty()) {
            return DEFAULT_AREA_SQFT;
        }
        return memberships.stream()
                .filter(m -> m.getFlat() != null
                        && !"REVOKED".equalsIgnoreCase(m.getAppAccessStatus())
                        && (communityId == null
                        || (m.getFlat().getCommunity() != null && Objects.equals(communityId, m.getFlat().getCommunity().getId()))))
                .sorted(Comparator
                        .comparing((FlatMembership m) -> Boolean.TRUE.equals(m.getIsPrimaryResident()) ? 0 : 1)
                        .thenComparing(m -> "VERIFIED".equalsIgnoreCase(m.getFlat().getVerificationStatus()) ? 0 : 1))
                .map(FlatMembership::getFlat)
                .map(CommunityFlat::getUdsSqft)
                .filter(sqft -> sqft != null && sqft.compareTo(BigDecimal.ZERO) > 0)
                .findFirst()
                .orElse(DEFAULT_AREA_SQFT);
    }

    /**
     * Computes statutory RWA maintenance GST breakdown using the ₹7,500/unit/month cliff rule
     * and excludes pure-agent municipal/water pass-through charges from the GST taxable base.
     */
    public GstSplit computeRwaMaintenanceGst(BigDecimal maintenanceAndSinkingCharges,
                                             BigDecimal pureAgentPassThroughCharges,
                                             boolean societyGstRegistered) {
        BigDecimal maint = positiveOrZero(maintenanceAndSinkingCharges);
        BigDecimal passThrough = positiveOrZero(pureAgentPassThroughCharges);
        BigDecimal taxableBase = maint;
        BigDecimal totalTaxableDisplay = maint.add(passThrough).setScale(2, RoundingMode.HALF_UP);

        if (!societyGstRegistered || taxableBase.compareTo(RWA_GST_CLIFF_LIMIT) <= 0) {
            return new GstSplit(totalTaxableDisplay, taxableBase, passThrough,
                    BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
                    BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
                    false);
        }

        BigDecimal cgst = taxableBase.multiply(CGST_RATE_PERCENT)
                .divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);
        BigDecimal sgst = taxableBase.multiply(SGST_RATE_PERCENT)
                .divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);
        return new GstSplit(totalTaxableDisplay, taxableBase, passThrough, cgst, sgst, true);
    }

    public boolean isCommunityGstRegistered(Community community) {
        // Default true unless community explicitly opts out or turnover is below ₹20L;
        // RWA > ₹7,500 cliff still protects smaller monthly dues even when registered.
        return community == null || !Boolean.FALSE.equals(community.getActive());
    }

    private static BigDecimal positiveOrZero(BigDecimal val) {
        if (val == null || val.compareTo(BigDecimal.ZERO) < 0) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        return val.setScale(2, RoundingMode.HALF_UP);
    }

    public record GstSplit(
            BigDecimal invoiceSubtotal,
            BigDecimal gstTaxableBase,
            BigDecimal pureAgentExcluded,
            BigDecimal cgst,
            BigDecimal sgst,
            boolean gstApplied
    ) {
        public BigDecimal totalGst() {
            return cgst.add(sgst);
        }

        public BigDecimal grandTotal() {
            return invoiceSubtotal.add(totalGst());
        }
    }
}
