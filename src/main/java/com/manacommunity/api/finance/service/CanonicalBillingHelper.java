package com.manacommunity.api.finance.service;

import com.manacommunity.api.model.Community;
import com.manacommunity.api.resident.model.CommunityFlat;
import com.manacommunity.api.resident.model.FlatMembership;
import com.manacommunity.api.resident.repository.FlatMembershipRepository;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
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
public class CanonicalBillingHelper {

    public static final BigDecimal RWA_GST_CLIFF_LIMIT = new BigDecimal("7500.00");
    public static final BigDecimal CGST_RATE_PERCENT = new BigDecimal("9.00");
    public static final BigDecimal SGST_RATE_PERCENT = new BigDecimal("9.00");
    public static final BigDecimal DEFAULT_GST_TURNOVER_THRESHOLD = new BigDecimal("2000000.00");
    private static final BigDecimal DEFAULT_AREA_SQFT = new BigDecimal("1000.00");
    private static final java.util.regex.Pattern GSTIN_PATTERN = java.util.regex.Pattern.compile("[0-9A-Z]{15}");

    private final FlatMembershipRepository flatMembershipRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.finance.office.CommunityBillingSettingsRepository billingSettingsRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.cfbos.tax.repository.TaxConfigRepository taxConfigRepository;

    @org.springframework.beans.factory.annotation.Autowired
    public CanonicalBillingHelper(FlatMembershipRepository flatMembershipRepository) {
        this.flatMembershipRepository = flatMembershipRepository;
    }

    public CanonicalBillingHelper(
            FlatMembershipRepository flatMembershipRepository,
            com.manacommunity.api.finance.office.CommunityBillingSettingsRepository billingSettingsRepository,
            com.manacommunity.api.cfbos.tax.repository.TaxConfigRepository taxConfigRepository) {
        this.flatMembershipRepository = flatMembershipRepository;
        this.billingSettingsRepository = billingSettingsRepository;
        this.taxConfigRepository = taxConfigRepository;
    }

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

    /** One flat to be billed, and the account that receives its invoice. */
    public record BillableUnit(AppUser billedTo, String flatLabel, BigDecimal areaSqft) {
    }

    /**
     * Turns the accounts of a community into the flats to bill: one unit per flat, never one per
     * account. Registered flats are billed to the primary owner (then any owner, then the primary
     * resident). Accounts that only carry a flat number are grouped by block and number. Accounts
     * linked to no flat, such as staff and administrators, are not billed.
     */
    public List<BillableUnit> resolveBillableUnits(Long communityId, List<AppUser> activeUsers) {
        Map<Long, AppUser> active = new LinkedHashMap<>();
        activeUsers.stream()
                .filter(u -> u.getId() != null)
                .sorted(Comparator.comparing(AppUser::getId))
                .forEach(u -> active.put(u.getId(), u));

        List<FlatMembership> memberships = flatMembershipRepository == null
                ? List.of() : flatMembershipRepository.findByCommunityIdWithFlatAndUser(communityId);

        Map<Long, List<FlatMembership>> byFlat = new TreeMap<>();
        Set<Long> membersOfAFlat = new HashSet<>();
        for (FlatMembership m : memberships) {
            if (m.getFlat() == null || m.getUser() == null || "REVOKED".equalsIgnoreCase(m.getAppAccessStatus())) {
                continue;
            }
            membersOfAFlat.add(m.getUser().getId());
            if (active.containsKey(m.getUser().getId())) {
                byFlat.computeIfAbsent(m.getFlat().getId(), id -> new ArrayList<>()).add(m);
            }
        }

        List<BillableUnit> units = new ArrayList<>();
        Set<String> billedKeys = new HashSet<>();
        Set<String> billedNumbers = new HashSet<>();
        for (List<FlatMembership> members : byFlat.values()) {
            FlatMembership payer = members.stream()
                    .min(Comparator.comparingInt(CanonicalBillingHelper::payerRank)
                            .thenComparing(m -> m.getUser().getId()))
                    .orElseThrow();
            CommunityFlat flat = payer.getFlat();
            BigDecimal area = flat.getUdsSqft() != null && flat.getUdsSqft().signum() > 0
                    ? flat.getUdsSqft() : DEFAULT_AREA_SQFT;
            units.add(new BillableUnit(active.get(payer.getUser().getId()),
                    label(flat.getTowerBlock(), flat.getFlatNumber()), area));
            billedKeys.add(key(flat.getTowerBlock(), flat.getFlatNumber()));
            billedNumbers.add(key(null, flat.getFlatNumber()));
        }

        for (AppUser user : active.values()) {
            if (membersOfAFlat.contains(user.getId()) || user.getFlatNo() == null || user.getFlatNo().isBlank()) {
                continue;
            }
            String block = user.getBlock() != null && !user.getBlock().isBlank() ? user.getBlock() : user.getTower();
            boolean alreadyBilled = block == null || block.isBlank()
                    ? billedNumbers.contains(key(null, user.getFlatNo()))
                    : billedKeys.contains(key(block, user.getFlatNo()));
            if (alreadyBilled) {
                continue;
            }
            units.add(new BillableUnit(user, label(block, user.getFlatNo()), DEFAULT_AREA_SQFT));
            billedKeys.add(key(block, user.getFlatNo()));
            billedNumbers.add(key(null, user.getFlatNo()));
        }
        return units;
    }

    /** Registered flats nobody active occupies: those that can be billed, and the labels of the rest. */
    public record VacantUnits(List<BillableUnit> billable, List<String> unbilled) {
    }

    /**
     * Finds the registered flats {@link #resolveBillableUnits} leaves out. Each is billed to its
     * owner on record, even one who has not used the app, otherwise to {@code payerForUnowned}
     * (the builder's or society's account) when one is given.
     */
    public VacantUnits resolveVacantUnits(Long communityId, List<BillableUnit> occupied,
                                          List<CommunityFlat> registered, AppUser payerForUnowned) {
        Set<String> billedKeys = new HashSet<>();
        occupied.forEach(unit -> billedKeys.add(compact(unit.flatLabel())));
        Map<Long, List<FlatMembership>> owners = new LinkedHashMap<>();
        for (FlatMembership m : flatMembershipRepository.findByCommunityIdWithFlatAndUser(communityId)) {
            if (m.getFlat() != null && m.getUser() != null && "OWNER".equalsIgnoreCase(m.getResidentType())
                    && !"REVOKED".equalsIgnoreCase(m.getAppAccessStatus())) {
                owners.computeIfAbsent(m.getFlat().getId(), id -> new ArrayList<>()).add(m);
            }
        }

        List<BillableUnit> billable = new ArrayList<>();
        List<String> unbilled = new ArrayList<>();
        for (CommunityFlat flat : registered.stream().sorted(Comparator.comparing(CommunityFlat::getId)).toList()) {
            String label = label(flat.getTowerBlock(), flat.getFlatNumber());
            if ("REJECTED".equalsIgnoreCase(flat.getVerificationStatus()) || !billedKeys.add(compact(label))) {
                continue;
            }
            AppUser payer = owners.getOrDefault(flat.getId(), List.of()).stream()
                    .min(Comparator.comparingInt(CanonicalBillingHelper::payerRank)
                            .thenComparing(m -> m.getUser().getId()))
                    .map(FlatMembership::getUser)
                    .orElse(payerForUnowned);
            if (payer == null) {
                unbilled.add(label);
                continue;
            }
            BigDecimal area = flat.getUdsSqft() != null && flat.getUdsSqft().signum() > 0
                    ? flat.getUdsSqft() : DEFAULT_AREA_SQFT;
            billable.add(new BillableUnit(payer, label, area));
        }
        return new VacantUnits(billable, unbilled);
    }

    private static String compact(String label) {
        return label.replaceAll("[^A-Za-z0-9]", "").toUpperCase();
    }

    private static int payerRank(FlatMembership m) {
        boolean owner = "OWNER".equalsIgnoreCase(m.getResidentType());
        boolean primary = Boolean.TRUE.equals(m.getIsPrimaryResident());
        if (owner && primary) return 0;
        if (owner) return 1;
        if (primary) return 2;
        return "TENANT".equalsIgnoreCase(m.getResidentType()) ? 3 : 4;
    }

    /** "A-204", cut to the 20 characters billing_run_line_item.flat_no holds. */
    private static String label(String block, String number) {
        String flat = number == null ? "" : number.trim();
        String b = block == null ? "" : block.trim();
        String label = b.isEmpty() || flat.toUpperCase().startsWith(b.toUpperCase() + "-") ? flat : b + "-" + flat;
        return label.length() > 20 ? label.substring(label.length() - 20) : label;
    }

    private static String key(String block, String number) {
        String flat = number == null ? "" : number.replaceAll("[^A-Za-z0-9]", "").toUpperCase();
        String b = block == null ? "" : block.replaceAll("[^A-Za-z0-9]", "").toUpperCase();
        return b + "|" + (!b.isEmpty() && flat.startsWith(b) && flat.length() > b.length()
                ? flat.substring(b.length()) : flat);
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
        return isCommunityGstRegistered(community != null ? community.getId() : null);
    }

    /**
     * Determines GST registration status for a community from explicit billing/tax configuration
     * (never from {@code Community.active}, which is a soft-delete flag).
     * <p>
     * Fail-closed: returns {@code false} when no registration or above-threshold turnover is configured.
     */
    public boolean isCommunityGstRegistered(Long communityId) {
        if (communityId != null && billingSettingsRepository != null) {
            var settingsOpt = billingSettingsRepository.findById(communityId);
            if (settingsOpt.isPresent()) {
                return isBillingSettingsGstRegistered(settingsOpt.get());
            }
        }
        return isGlobalTaxConfigGstRegistered();
    }

    public boolean isBillingSettingsGstRegistered(
            com.manacommunity.api.finance.office.CommunityBillingSettings settings) {
        if (settings == null) {
            return false;
        }
        BigDecimal threshold = settings.getGstTurnoverThreshold() != null
                && settings.getGstTurnoverThreshold().signum() > 0
                ? settings.getGstTurnoverThreshold()
                : DEFAULT_GST_TURNOVER_THRESHOLD;
        boolean exceedsTurnoverThreshold = settings.getAnnualTurnover() != null
                && settings.getAnnualTurnover().compareTo(threshold) > 0;
        if (exceedsTurnoverThreshold) {
            return true;
        }
        if (Boolean.FALSE.equals(settings.getGstRegistered())) {
            return false;
        }
        if (Boolean.TRUE.equals(settings.getGstRegistered())) {
            return true;
        }
        return isValidGstin(settings.getGstin());
    }

    private boolean isGlobalTaxConfigGstRegistered() {
        if (taxConfigRepository == null) {
            return false;
        }
        var configs = taxConfigRepository.findAll();
        if (configs == null || configs.isEmpty()) {
            return false;
        }
        var config = configs.get(0);
        if (Boolean.FALSE.equals(config.getIsGstRegistered())) {
            return false;
        }
        if (Boolean.TRUE.equals(config.getIsGstRegistered())) {
            return true;
        }
        return isValidGstin(config.getCommunityGstin());
    }

    public static boolean isValidGstin(String gstin) {
        if (gstin == null) {
            return false;
        }
        String normalized = gstin.trim().toUpperCase();
        return !normalized.isEmpty() && GSTIN_PATTERN.matcher(normalized).matches();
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
