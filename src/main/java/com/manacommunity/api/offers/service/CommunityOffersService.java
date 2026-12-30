package com.manacommunity.api.offers.service;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.finance.office.FinanceOffice;
import com.manacommunity.api.offers.entity.*;
import com.manacommunity.api.offers.repository.*;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Deals from local businesses for one society: the office adds businesses, offers and coupons; residents take
 * vouchers and start group buys. Everything is limited to the caller's own society. No money moves here.
 */
@Service
@RequiredArgsConstructor
@Transactional
public class CommunityOffersService {

    private static final Map<String, String> CATEGORIES = new LinkedHashMap<>();

    static {
        CATEGORIES.put("FOOD", "Food & Grocery");
        CATEGORIES.put("SERVICES", "Services");
        CATEGORIES.put("RETAIL", "Retail");
        CATEGORIES.put("FITNESS", "Fitness & Wellness");
        CATEGORIES.put("EDUCATION", "Education");
    }

    private static final Set<String> DEAL_TYPES = Set.of("DISCOUNT", "FIXED_PRICE", "PERCENTAGE_OFF",
            "BUY_ONE_GET_ONE", "FREE_SERVICE", "COMMUNITY_PRICE", "GROUP_OFFER");
    private static final String VOUCHER_LETTERS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final BigDecimal MARKETPLACE_COMMISSION_PCT = new BigDecimal("2.00");
    private static final BigDecimal GROUP_BUY_PLATFORM_PCT = new BigDecimal("3.00");
    private static final BigDecimal GROUP_BUY_RESERVE_PCT = new BigDecimal("1.00");

    private final CoBusinessRepository businesses;
    private final CoOfferRepository offers;
    private final CoClaimRepository claims;
    private final CoCouponRepository coupons;
    private final CoDemandPoolRepository pools;
    private final CoDemandSupporterRepository supporters;
    private final AppUserRepository users;

    @Value("${app.offers.platform-commission-pct:3.00}")
    private BigDecimal offersCommissionPct = new BigDecimal("3.00");

    // ── What the app shows ───────────────────────────────────────────────

    public record Category(String id, String code, String name, boolean active, int itemCount) {
    }

    public record Business(String id, String name, String categoryName, String categoryCode, String tagline,
                           String description, String address, String phone, String openingHours,
                           String societyDiscount, double averageRating, int reviewCount, int activeDealsCount,
                           String partnershipTier, boolean isVerified) {
    }

    public record Offer(String id, String businessId, String businessName, String categoryName, String categoryCode,
                        String title, String tagline, String description, String dealType,
                        BigDecimal discountPercentage, BigDecimal originalPrice, BigDecimal communityPrice,
                        LocalDate validUntil, long claimedCount, Integer maxClaims, boolean isExclusive,
                        List<String> termsAndConditions, boolean userHasClaimed) {
    }

    public record Claim(String id, String offerId, String offerTitle, String businessName, String businessAddress,
                        String businessPhone, String discountSummary, String voucherCode, String counterPin,
                        LocalDateTime claimedAt, LocalDate validUntil, String status, String qrCodeUrl,
                        BigDecimal savingsAmount, List<String> termsAndConditions, LocalDateTime redeemedAt) {
    }

    public record Coupon(String id, String code, String title, String businessId, String businessName,
                         String discountType, BigDecimal discountValue, BigDecimal minOrderAmount,
                         BigDecimal maxDiscountAmount, LocalDate validUntil, String status) {
    }

    public record CouponCheck(boolean valid, String couponId, String code, String message, BigDecimal discountValue,
                              BigDecimal originalAmount, BigDecimal calculatedDiscount, BigDecimal finalPayableAmount) {
    }

    public record VoucherCheck(boolean valid, String claimId, String redemptionCode, String offerTitle,
                               String businessName, String residentName, boolean alreadyRedeemed, boolean isExpired,
                               String message) {
    }

    public record Pool(String id, String title, String category, String targetProduct, String description,
                       BigDecimal regularPrice, BigDecimal discountedPrice, int targetCount, int currentSupporters,
                       LocalDate deadline, boolean userSupported, String status, BigDecimal minimumSavingsAmount,
                       String initiatorName, String initiatorFlat) {
    }

    public record SettlementBatchView(String id, String settlementNumber, String businessId, String businessName,
                                      LocalDate periodStart, LocalDate periodEnd, int totalRedemptions,
                                      BigDecimal grossSalesAmount, BigDecimal totalCommissionAmount,
                                      BigDecimal netPayoutAmount, String status, String payoutReference,
                                      LocalDateTime settledAt) {
    }

    public record CommercialPolicyView(String businessModel, boolean saasSubscriptionEnabled,
                                       BigDecimal marketplaceCommissionPct, BigDecimal groupBuyPlatformCommissionPct,
                                       BigDecimal groupBuyCommunityReservePct, BigDecimal offersCommissionPct,
                                       boolean promotedListingsEnabled) {
    }

    // ── What is sent in ──────────────────────────────────────────────────

    public record BusinessInput(String name, String categoryCode, String tagline, String description, String address,
                                String phone, String openingHours, String societyDiscount) {
    }

    public record OfferInput(Long businessId, String title, String tagline, String description, String dealType,
                             BigDecimal discountPercentage, BigDecimal originalPrice, BigDecimal communityPrice,
                             LocalDate validUntil, Integer maxClaims, String terms) {
    }

    public record CouponInput(Long businessId, String code, String title, String discountType, BigDecimal discountValue,
                              BigDecimal minOrderAmount, BigDecimal maxDiscountAmount, LocalDate validUntil) {
    }

    public record PoolInput(String title, String category, String targetProduct, String description,
                            BigDecimal regularPrice, BigDecimal discountedPrice, Integer targetCount,
                            LocalDate deadline) {
    }

    // ── Browsing ─────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<Category> categories(AppUser user) {
        Long communityId = FinanceOffice.communityOf(user);
        Map<String, Long> count = businesses.findByCommunityIdAndActiveTrueOrderByName(communityId).stream()
                .collect(Collectors.groupingBy(CoBusiness::getCategoryCode, Collectors.counting()));
        return CATEGORIES.entrySet().stream()
                .map(e -> new Category(e.getKey(), e.getKey(), e.getValue(), true,
                        count.getOrDefault(e.getKey(), 0L).intValue()))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<Business> businesses(AppUser user) {
        Long communityId = FinanceOffice.communityOf(user);
        Map<Long, Long> deals = liveOffers(communityId).stream()
                .collect(Collectors.groupingBy(CoOffer::getBusinessId, Collectors.counting()));
        return businesses.findByCommunityIdAndActiveTrueOrderByName(communityId).stream()
                .map(b -> view(b, deals.getOrDefault(b.getId(), 0L).intValue()))
                .toList();
    }

    @Transactional(readOnly = true)
    public Business business(AppUser user, Long id) {
        CoBusiness b = requireBusiness(id, FinanceOffice.communityOf(user));
        return view(b, (int) liveOffers(b.getCommunityId()).stream().filter(o -> o.getBusinessId().equals(id)).count());
    }

    @Transactional(readOnly = true)
    public List<Offer> offers(AppUser user) {
        Long communityId = FinanceOffice.communityOf(user);
        Map<Long, CoBusiness> shops = shops(communityId);
        Set<Long> mine = claims.findByUserIdAndCommunityIdOrderByClaimedAtDesc(user.getId(), communityId).stream()
                .map(CoClaim::getOfferId).collect(Collectors.toSet());
        return liveOffers(communityId).stream()
                .filter(o -> shops.containsKey(o.getBusinessId()))
                .map(o -> view(o, shops.get(o.getBusinessId()), claims.countByOfferId(o.getId()), mine.contains(o.getId())))
                .toList();
    }

    // ── Vouchers ─────────────────────────────────────────────────────────

    /** One voucher per resident per offer; asking again returns the one already held. */
    public Claim claim(AppUser user, Long offerId) {
        Long communityId = FinanceOffice.communityOf(user);
        CoOffer offer = offers.lockForClaim(offerId, communityId)
                .orElseThrow(() -> new ResourceNotFoundException("Offer", offerId));
        Optional<CoClaim> held = claims.findByOfferIdAndUserId(offerId, user.getId());
        if (held.isPresent()) return view(held.get(), offer);
        if (!offer.isActive() || offer.getValidUntil().isBefore(LocalDate.now())) {
            throw new InvalidInputException("This offer has ended.");
        }
        if (offer.getMaxClaims() != null && claims.countByOfferId(offerId) >= offer.getMaxClaims()) {
            throw new InvalidInputException("All vouchers for this offer have been taken.");
        }
        CoClaim claim = claims.save(CoClaim.builder()
                .communityId(communityId).offerId(offerId).userId(user.getId())
                .voucherCode(voucherCode())
                .counterPin(String.format("%04d", RANDOM.nextInt(10_000)))
                .claimedAt(LocalDateTime.now())
                .build());
        return view(claim, offer);
    }

    @Transactional(readOnly = true)
    public List<Claim> myClaims(AppUser user) {
        Long communityId = FinanceOffice.communityOf(user);
        return claims.findByUserIdAndCommunityIdOrderByClaimedAtDesc(user.getId(), communityId).stream()
                .flatMap(c -> offers.findByIdAndCommunityId(c.getOfferId(), communityId).stream().map(o -> view(c, o)))
                .toList();
    }

    /** Marks a voucher used. The resident holding it can do this at the counter, and so can the office. */
    public Claim redeem(AppUser user, Long claimId) {
        Long communityId = FinanceOffice.communityOf(user);
        CoClaim claim = claims.findByIdAndCommunityId(claimId, communityId)
                .filter(c -> c.getUserId().equals(user.getId()) || FinanceOffice.is(user))
                .orElseThrow(() -> new ResourceNotFoundException("Voucher", claimId));
        CoOffer offer = offers.findByIdAndCommunityId(claim.getOfferId(), communityId)
                .orElseThrow(() -> new ResourceNotFoundException("Offer", claim.getOfferId()));
        if (claim.getRedeemedAt() != null) throw new InvalidInputException("This voucher has already been used.");
        if (offer.getValidUntil().isBefore(LocalDate.now())) throw new InvalidInputException("This voucher has expired.");
        claim.setRedeemedAt(LocalDateTime.now());
        claim.setRedeemedBy(user.getId());
        return view(claims.save(claim), offer);
    }

    /** For the office to check a code shown to them. */
    @Transactional(readOnly = true)
    public VoucherCheck checkVoucher(AppUser office, String code) {
        Long communityId = FinanceOffice.require(office);
        String wanted = code == null ? "" : code.trim().toUpperCase(Locale.ROOT);
        CoClaim claim = claims.findByVoucherCodeAndCommunityId(wanted, communityId).orElse(null);
        CoOffer offer = claim == null ? null : offers.findByIdAndCommunityId(claim.getOfferId(), communityId).orElse(null);
        if (offer == null) {
            return new VoucherCheck(false, null, wanted, null, null, null, false, false, "No voucher has this code.");
        }
        boolean used = claim.getRedeemedAt() != null;
        boolean expired = offer.getValidUntil().isBefore(LocalDate.now());
        String shop = businesses.findByIdAndCommunityId(offer.getBusinessId(), communityId).map(CoBusiness::getName).orElse(null);
        String resident = users.findById(claim.getUserId()).map(AppUser::getName).orElse(null);
        return new VoucherCheck(!used && !expired, String.valueOf(claim.getId()), wanted, offer.getTitle(), shop, resident,
                used, expired, used ? "Already used." : expired ? "Expired." : "Valid.");
    }

    // ── Coupons ──────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<Coupon> coupons(AppUser user) {
        Long communityId = FinanceOffice.communityOf(user);
        Map<Long, CoBusiness> shops = shops(communityId);
        return coupons.findByCommunityIdAndActiveTrueOrderByValidUntil(communityId).stream()
                .map(c -> view(c, c.getBusinessId() == null ? null : shops.get(c.getBusinessId())))
                .toList();
    }

    /** What a coupon takes off an order of a given size. */
    @Transactional(readOnly = true)
    public CouponCheck checkCoupon(AppUser user, String code, BigDecimal amount) {
        Long communityId = FinanceOffice.communityOf(user);
        if (amount == null || amount.signum() <= 0) throw new InvalidInputException("Give the order amount.");
        String wanted = code == null ? "" : code.trim().toUpperCase(Locale.ROOT);
        CoCoupon c = coupons.findByCommunityIdAndCodeIgnoreCase(communityId, wanted).orElse(null);
        String problem = c == null || !c.isActive() ? "This coupon code is not valid."
                : c.getValidUntil().isBefore(LocalDate.now()) ? "This coupon has expired."
                : c.getMinOrder() != null && amount.compareTo(c.getMinOrder()) < 0
                ? "The order must be at least ₹" + c.getMinOrder().stripTrailingZeros().toPlainString() + "." : null;
        if (problem != null) {
            return new CouponCheck(false, null, wanted, problem, null, amount, BigDecimal.ZERO, amount);
        }
        BigDecimal off = "PERCENTAGE".equals(c.getDiscountType())
                ? amount.multiply(c.getDiscountValue()).divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP)
                : c.getDiscountValue();
        if (c.getMaxDiscount() != null) off = off.min(c.getMaxDiscount());
        off = off.min(amount);
        return new CouponCheck(true, String.valueOf(c.getId()), wanted, "Coupon applied.", c.getDiscountValue(), amount,
                off, amount.subtract(off));
    }

    // ── Group buys ───────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<Pool> pools(AppUser user) {
        return pools.findByCommunityIdOrderByCreatedAtDesc(FinanceOffice.communityOf(user)).stream()
                .map(p -> view(p, user))
                .toList();
    }

    /** Any resident can start one, and counts as its first supporter. */
    public Pool startPool(AppUser user, PoolInput in) {
        Long communityId = FinanceOffice.communityOf(user);
        BigDecimal regular = money(in.regularPrice(), "Regular price");
        BigDecimal reduced = money(in.discountedPrice(), "Group price");
        if (reduced.compareTo(regular) >= 0) throw new InvalidInputException("The group price must be lower than the regular price.");
        int target = in.targetCount() == null ? 10 : in.targetCount();
        if (target < 2 || target > 10_000) throw new InvalidInputException("A group buy needs between 2 and 10,000 people.");
        LocalDate deadline = in.deadline() == null ? LocalDate.now().plusDays(30) : in.deadline();
        if (deadline.isBefore(LocalDate.now())) throw new InvalidInputException("The closing date has passed.");
        CoDemandPool pool = pools.save(CoDemandPool.builder()
                .communityId(communityId).title(required(in.title(), "Title", 160))
                .category(trimmed(in.category(), 40)).targetProduct(required(in.targetProduct(), "Product", 200))
                .description(trimmed(in.description(), 1000)).regularPrice(regular).discountedPrice(reduced)
                .targetCount(target).deadline(deadline).createdBy(user.getId()).createdAt(LocalDateTime.now())
                .build());
        supporters.save(CoDemandSupporter.builder().poolId(pool.getId()).userId(user.getId()).build());
        return view(pool, user);
    }

    /** Joins the group buy, or leaves it if already in. */
    public Pool toggleSupport(AppUser user, Long poolId) {
        CoDemandPool pool = pools.findByIdAndCommunityId(poolId, FinanceOffice.communityOf(user))
                .orElseThrow(() -> new ResourceNotFoundException("Group buy", poolId));
        if (pool.getDeadline().isBefore(LocalDate.now())) throw new InvalidInputException("This group buy has closed.");
        supporters.findByPoolIdAndUserId(poolId, user.getId()).ifPresentOrElse(supporters::delete,
                () -> supporters.save(CoDemandSupporter.builder().poolId(poolId).userId(user.getId()).build()));
        return view(pool, user);
    }

    // ── Office ───────────────────────────────────────────────────────────

    public Business addBusiness(AppUser office, BusinessInput in) {
        Long communityId = FinanceOffice.require(office);
        String category = in.categoryCode() == null ? "" : in.categoryCode().trim().toUpperCase(Locale.ROOT);
        if (!CATEGORIES.containsKey(category)) throw new InvalidInputException("Choose a category.");
        return view(businesses.save(CoBusiness.builder()
                .communityId(communityId).name(required(in.name(), "Business name", 160)).categoryCode(category)
                .tagline(trimmed(in.tagline(), 200)).description(trimmed(in.description(), 2000))
                .address(trimmed(in.address(), 300)).phone(trimmed(in.phone(), 20))
                .openingHours(trimmed(in.openingHours(), 120)).societyDiscount(trimmed(in.societyDiscount(), 120))
                .active(true).createdAt(LocalDateTime.now()).build()), 0);
    }

    public Offer addOffer(AppUser office, OfferInput in) {
        Long communityId = FinanceOffice.require(office);
        if (in.businessId() == null) throw new InvalidInputException("Choose the business.");
        CoBusiness shop = requireBusiness(in.businessId(), communityId);
        String type = in.dealType() == null ? "" : in.dealType().trim().toUpperCase(Locale.ROOT);
        if (!DEAL_TYPES.contains(type)) throw new InvalidInputException("Choose the kind of deal.");
        if (in.validUntil() == null || in.validUntil().isBefore(LocalDate.now())) {
            throw new InvalidInputException("Give the last day the offer is valid.");
        }
        BigDecimal percent = in.discountPercentage();
        if (percent != null && (percent.signum() <= 0 || percent.compareTo(new BigDecimal("100")) > 0)) {
            throw new InvalidInputException("A percentage must be above 0 and at most 100.");
        }
        if (in.maxClaims() != null && in.maxClaims() < 1) throw new InvalidInputException("Allow at least one voucher.");
        CoOffer saved = offers.save(CoOffer.builder()
                .communityId(communityId).businessId(shop.getId()).title(required(in.title(), "Title", 160))
                .tagline(trimmed(in.tagline(), 200)).description(trimmed(in.description(), 2000)).dealType(type)
                .discountPercentage(percent).originalPrice(optionalMoney(in.originalPrice(), "Original price"))
                .communityPrice(optionalMoney(in.communityPrice(), "Society price")).validUntil(in.validUntil())
                .maxClaims(in.maxClaims()).terms(trimmed(in.terms(), 2000)).active(true).createdAt(LocalDateTime.now())
                .build());
        return view(saved, shop, 0, false);
    }

    public Coupon addCoupon(AppUser office, CouponInput in) {
        Long communityId = FinanceOffice.require(office);
        String code = required(in.code(), "Code", 30).toUpperCase(Locale.ROOT);
        if (coupons.findByCommunityIdAndCodeIgnoreCase(communityId, code).isPresent()) {
            throw new InvalidInputException("That code is already in use.");
        }
        String type = in.discountType() == null ? "" : in.discountType().trim().toUpperCase(Locale.ROOT);
        if (!type.equals("PERCENTAGE") && !type.equals("FLAT_AMOUNT")) {
            throw new InvalidInputException("The discount is a percentage or a flat amount.");
        }
        BigDecimal value = money(in.discountValue(), "Discount");
        if (type.equals("PERCENTAGE") && value.compareTo(new BigDecimal("100")) > 0) {
            throw new InvalidInputException("A percentage cannot be more than 100.");
        }
        if (in.validUntil() == null || in.validUntil().isBefore(LocalDate.now())) {
            throw new InvalidInputException("Give the last day the coupon is valid.");
        }
        CoBusiness shop = in.businessId() == null ? null : requireBusiness(in.businessId(), communityId);
        return view(coupons.save(CoCoupon.builder()
                .communityId(communityId).businessId(shop == null ? null : shop.getId()).code(code)
                .title(required(in.title(), "Title", 160)).discountType(type).discountValue(value)
                .minOrder(optionalMoney(in.minOrderAmount(), "Minimum order"))
                .maxDiscount(optionalMoney(in.maxDiscountAmount(), "Maximum discount"))
                .validUntil(in.validUntil()).active(true).build()), shop);
    }

    /** Removing hides it from residents; vouchers already taken are kept. */
    public void removeBusiness(AppUser office, Long id) {
        CoBusiness b = requireBusiness(id, FinanceOffice.require(office));
        b.setActive(false);
        businesses.save(b);
    }

    public void removeOffer(AppUser office, Long id) {
        CoOffer o = offers.findByIdAndCommunityId(id, FinanceOffice.require(office))
                .orElseThrow(() -> new ResourceNotFoundException("Offer", id));
        o.setActive(false);
        offers.save(o);
    }

    public void removeCoupon(AppUser office, Long id) {
        CoCoupon c = coupons.findByIdAndCommunityId(id, FinanceOffice.require(office))
                .orElseThrow(() -> new ResourceNotFoundException("Coupon", id));
        c.setActive(false);
        coupons.save(c);
    }

    // ── Helpers ──────────────────────────────────────────────────────────

    private List<CoOffer> liveOffers(Long communityId) {
        LocalDate today = LocalDate.now();
        return offers.findByCommunityIdAndActiveTrueOrderByValidUntil(communityId).stream()
                .filter(o -> !o.getValidUntil().isBefore(today))
                .toList();
    }

    private Map<Long, CoBusiness> shops(Long communityId) {
        return businesses.findByCommunityIdAndActiveTrueOrderByName(communityId).stream()
                .collect(Collectors.toMap(CoBusiness::getId, Function.identity()));
    }

    private CoBusiness requireBusiness(Long id, Long communityId) {
        return businesses.findByIdAndCommunityId(id, communityId)
                .orElseThrow(() -> new ResourceNotFoundException("Business", id));
    }

    /** Returns society-scoped offer settlements calculated with the configured platform commission rate. */
    @Transactional(readOnly = true)
    public List<SettlementBatchView> settlements(AppUser user) {
        Long communityId = FinanceOffice.communityOf(user);
        List<CoClaim> redeemed = claims.findByCommunityIdAndRedeemedAtIsNotNullOrderByRedeemedAtDesc(communityId);
        if (redeemed.isEmpty()) {
            return List.of();
        }
        Map<Long, CoBusiness> shops = shops(communityId);
        Map<Long, CoOffer> offerCache = new HashMap<>();
        Map<Long, List<CoClaim>> byBusiness = new LinkedHashMap<>();
        Map<Long, BigDecimal> grossByBusiness = new LinkedHashMap<>();

        for (CoClaim claim : redeemed) {
            CoOffer offer = offerCache.computeIfAbsent(claim.getOfferId(),
                    id -> offers.findByIdAndCommunityId(id, communityId).orElse(null));
            if (offer == null) continue;
            BigDecimal txAmount = offer.getCommunityPrice() != null && offer.getCommunityPrice().signum() > 0
                    ? offer.getCommunityPrice()
                    : (offer.getOriginalPrice() != null && offer.getOriginalPrice().signum() > 0
                    ? offer.getOriginalPrice() : BigDecimal.ZERO);
            if (txAmount.signum() <= 0) continue;

            byBusiness.computeIfAbsent(offer.getBusinessId(), k -> new ArrayList<>()).add(claim);
            grossByBusiness.merge(offer.getBusinessId(), txAmount, BigDecimal::add);
        }

        BigDecimal rate = offersCommissionPct != null ? offersCommissionPct : new BigDecimal("3.00");
        List<SettlementBatchView> batches = new ArrayList<>();
        for (Map.Entry<Long, List<CoClaim>> entry : byBusiness.entrySet()) {
            Long businessId = entry.getKey();
            List<CoClaim> bizClaims = entry.getValue();
            BigDecimal gross = grossByBusiness.getOrDefault(businessId, BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
            BigDecimal commission = gross.multiply(rate).divide(HUNDRED, 2, RoundingMode.HALF_UP);
            BigDecimal netPayout = gross.subtract(commission);

            LocalDate start = bizClaims.stream().map(c -> c.getRedeemedAt().toLocalDate()).min(LocalDate::compareTo).orElse(LocalDate.now());
            LocalDate end = bizClaims.stream().map(c -> c.getRedeemedAt().toLocalDate()).max(LocalDate::compareTo).orElse(LocalDate.now());
            CoBusiness shop = shops.get(businessId);
            String businessName = shop != null ? shop.getName() : ("Business #" + businessId);

            batches.add(new SettlementBatchView(
                    "OFR-" + communityId + "-" + businessId,
                    "STL-OFR-" + communityId + "-" + businessId,
                    String.valueOf(businessId),
                    businessName,
                    start,
                    end,
                    bizClaims.size(),
                    gross,
                    commission,
                    netPayout,
                    "PENDING",
                    null,
                    null
            ));
        }
        return List.copyOf(batches);
    }

    /** Locked pilot commercial rules: SaaS + flat commissions, promoted-listing tiers off. */
    @Transactional(readOnly = true)
    public CommercialPolicyView commercialPolicy() {
        BigDecimal rate = offersCommissionPct != null ? offersCommissionPct : new BigDecimal("3.00");
        return new CommercialPolicyView(
                "SAAS_SUBSCRIPTION_AND_FLAT_COMMISSION",
                true,
                MARKETPLACE_COMMISSION_PCT,
                GROUP_BUY_PLATFORM_PCT,
                GROUP_BUY_RESERVE_PCT,
                rate,
                false
        );
    }

    private static Business view(CoBusiness b, int deals) {
        return new Business(String.valueOf(b.getId()), b.getName(), CATEGORIES.get(b.getCategoryCode()),
                b.getCategoryCode(), b.getTagline(), b.getDescription(), b.getAddress(), b.getPhone(),
                b.getOpeningHours(), b.getSocietyDiscount(), 0, 0, deals, "NONE", true);
    }

    private static Offer view(CoOffer o, CoBusiness shop, long claimed, boolean mine) {
        return new Offer(String.valueOf(o.getId()), String.valueOf(shop.getId()), shop.getName(),
                CATEGORIES.get(shop.getCategoryCode()), shop.getCategoryCode(), o.getTitle(), o.getTagline(),
                o.getDescription() == null ? "" : o.getDescription(), o.getDealType(), o.getDiscountPercentage(),
                o.getOriginalPrice(), o.getCommunityPrice(), o.getValidUntil(), claimed, o.getMaxClaims(), true,
                lines(o.getTerms()), mine);
    }

    private Claim view(CoClaim c, CoOffer o) {
        CoBusiness shop = businesses.findByIdAndCommunityId(o.getBusinessId(), o.getCommunityId()).orElse(null);
        String status = c.getRedeemedAt() != null ? "REDEEMED"
                : o.getValidUntil().isBefore(LocalDate.now()) ? "EXPIRED" : "ACTIVE";
        BigDecimal saving = o.getOriginalPrice() != null && o.getCommunityPrice() != null
                ? o.getOriginalPrice().subtract(o.getCommunityPrice()).max(BigDecimal.ZERO) : null;
        String summary = o.getDiscountPercentage() != null
                ? o.getDiscountPercentage().stripTrailingZeros().toPlainString() + "% off"
                : o.getCommunityPrice() != null ? "Society price ₹" + o.getCommunityPrice().stripTrailingZeros().toPlainString()
                : o.getTagline() != null ? o.getTagline() : o.getTitle();
        // No QR image address: the code itself is shown, and is never sent to an outside QR service.
        return new Claim(String.valueOf(c.getId()), String.valueOf(o.getId()), o.getTitle(),
                shop == null ? "" : shop.getName(), shop == null ? null : shop.getAddress(),
                shop == null ? null : shop.getPhone(), summary, c.getVoucherCode(), c.getCounterPin(), c.getClaimedAt(),
                o.getValidUntil(), status, "", saving, lines(o.getTerms()), c.getRedeemedAt());
    }

    private static Coupon view(CoCoupon c, CoBusiness shop) {
        return new Coupon(String.valueOf(c.getId()), c.getCode(), c.getTitle(),
                shop == null ? null : String.valueOf(shop.getId()), shop == null ? null : shop.getName(),
                c.getDiscountType(), c.getDiscountValue(), c.getMinOrder(), c.getMaxDiscount(), c.getValidUntil(),
                c.getValidUntil().isBefore(LocalDate.now()) ? "EXPIRED" : c.isActive() ? "ACTIVE" : "DISABLED");
    }

    private Pool view(CoDemandPool p, AppUser user) {
        List<CoDemandSupporter> in = supporters.findByPoolId(p.getId());
        AppUser starter = users.findById(p.getCreatedBy()).orElse(null);
        return new Pool(String.valueOf(p.getId()), p.getTitle(), p.getCategory() == null ? "General" : p.getCategory(),
                p.getTargetProduct(), p.getDescription(), p.getRegularPrice(), p.getDiscountedPrice(), p.getTargetCount(),
                in.size(), p.getDeadline(), in.stream().anyMatch(s -> s.getUserId().equals(user.getId())),
                in.size() >= p.getTargetCount() ? "LOCKED_IN" : "GATHERING",
                p.getRegularPrice().subtract(p.getDiscountedPrice()),
                starter == null ? null : starter.getName(), starter == null ? null : starter.getFlatNo());
    }

    private static List<String> lines(String text) {
        return text == null ? List.of() : Arrays.stream(text.split("\r?\n")).filter(l -> !l.isBlank()).toList();
    }

    private static String voucherCode() {
        StringBuilder code = new StringBuilder("MANA-");
        for (int i = 0; i < 8; i++) code.append(VOUCHER_LETTERS.charAt(RANDOM.nextInt(VOUCHER_LETTERS.length())));
        return code.toString();
    }

    private static String required(String value, String what, int max) {
        String v = trimmed(value, max);
        if (v == null) throw new InvalidInputException(what + " is required.");
        return v;
    }

    private static String trimmed(String value, int max) {
        if (value == null || value.isBlank()) return null;
        String v = value.trim();
        if (v.length() > max) throw new InvalidInputException("Keep it to " + max + " characters.");
        return v;
    }

    private static BigDecimal money(BigDecimal value, String what) {
        if (value == null || value.signum() <= 0 || value.compareTo(new BigDecimal("10000000")) > 0
                || value.stripTrailingZeros().scale() > 2) {
            throw new InvalidInputException(what + " must be above zero, in rupees and paise.");
        }
        return value;
    }

    private static BigDecimal optionalMoney(BigDecimal value, String what) {
        return value == null ? null : money(value, what);
    }
}
