package com.manacommunity.api.offers;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.offers.entity.CoBusiness;
import com.manacommunity.api.offers.entity.CoClaim;
import com.manacommunity.api.offers.entity.CoCoupon;
import com.manacommunity.api.offers.entity.CoOffer;
import com.manacommunity.api.offers.repository.*;
import com.manacommunity.api.offers.service.CommunityOffersService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class CommunityOffersServiceTest {

    private final CoBusinessRepository businesses = mock(CoBusinessRepository.class);
    private final CoOfferRepository offers = mock(CoOfferRepository.class);
    private final CoClaimRepository claims = mock(CoClaimRepository.class);
    private final CoCouponRepository coupons = mock(CoCouponRepository.class);
    private final CommunityOffersService service = new CommunityOffersService(businesses, offers, claims, coupons,
            mock(CoDemandPoolRepository.class), mock(CoDemandSupporterRepository.class), mock(AppUserRepository.class));

    private static AppUser user(long id, String role) {
        Community community = new Community();
        community.setId(7L);
        AppUser user = new AppUser();
        user.setId(id);
        user.setRole(role);
        user.setCommunity(community);
        return user;
    }

    private static CoOffer offer(LocalDate until, Integer max) {
        return CoOffer.builder().id(3L).communityId(7L).businessId(2L).title("Dosa deal").validUntil(until)
                .maxClaims(max).active(true).discountPercentage(new BigDecimal("20")).build();
    }

    @Test
    @DisplayName("a voucher is refused once the offer is over or used up")
    void claimingLimits() {
        when(claims.findByOfferIdAndUserId(3L, 5L)).thenReturn(Optional.empty());
        when(offers.lockForClaim(3L, 7L)).thenReturn(Optional.of(offer(LocalDate.now().minusDays(1), null)));
        assertThatThrownBy(() -> service.claim(user(5, "RESIDENT"), 3L)).hasMessageContaining("ended");

        when(offers.lockForClaim(3L, 7L)).thenReturn(Optional.of(offer(LocalDate.now().plusDays(1), 2)));
        when(claims.countByOfferId(3L)).thenReturn(2L);
        assertThatThrownBy(() -> service.claim(user(5, "RESIDENT"), 3L)).hasMessageContaining("have been taken");
        verify(claims, never()).save(any());
    }

    @Test
    @DisplayName("asking twice gives back the same voucher")
    void oneVoucherEach() {
        when(offers.lockForClaim(3L, 7L)).thenReturn(Optional.of(offer(LocalDate.now().plusDays(1), null)));
        when(claims.findByOfferIdAndUserId(3L, 5L)).thenReturn(Optional.of(
                CoClaim.builder().id(9L).userId(5L).offerId(3L).voucherCode("MANA-ABC").counterPin("1234").build()));

        assertThat(service.claim(user(5, "RESIDENT"), 3L).voucherCode()).isEqualTo("MANA-ABC");
        verify(claims, never()).save(any());
    }

    @Test
    @DisplayName("a neighbour cannot use someone else's voucher, and a voucher works once")
    void redeeming() {
        CoClaim claim = CoClaim.builder().id(9L).communityId(7L).userId(5L).offerId(3L).voucherCode("MANA-ABC")
                .counterPin("1234").build();
        when(claims.findByIdAndCommunityId(9L, 7L)).thenReturn(Optional.of(claim));
        when(claims.save(any())).thenAnswer(call -> call.getArgument(0));
        when(offers.findByIdAndCommunityId(3L, 7L)).thenReturn(Optional.of(offer(LocalDate.now().plusDays(1), null)));

        assertThatThrownBy(() -> service.redeem(user(6, "RESIDENT"), 9L)).isInstanceOf(ResourceNotFoundException.class);
        assertThat(service.redeem(user(5, "RESIDENT"), 9L).status()).isEqualTo("REDEEMED");
        assertThatThrownBy(() -> service.redeem(user(5, "RESIDENT"), 9L)).hasMessageContaining("already been used");
    }

    @Test
    @DisplayName("a coupon takes off its share, up to its cap, and only above the minimum order")
    void couponMaths() {
        when(coupons.findByCommunityIdAndCodeIgnoreCase(7L, "SAVE20")).thenReturn(Optional.of(CoCoupon.builder()
                .id(1L).code("SAVE20").discountType("PERCENTAGE").discountValue(new BigDecimal("20"))
                .minOrder(new BigDecimal("300")).maxDiscount(new BigDecimal("150"))
                .validUntil(LocalDate.now()).active(true).build()));
        AppUser resident = user(5, "RESIDENT");

        assertThat(service.checkCoupon(resident, "save20", new BigDecimal("500")).calculatedDiscount())
                .isEqualByComparingTo("100");
        assertThat(service.checkCoupon(resident, "save20", new BigDecimal("5000")).calculatedDiscount())
                .isEqualByComparingTo("150");
        assertThat(service.checkCoupon(resident, "save20", new BigDecimal("100")).valid()).isFalse();
        assertThat(service.checkCoupon(resident, "NOPE", new BigDecimal("500")).valid()).isFalse();
    }

    @Test
    @DisplayName("residents cannot add businesses or check other people's codes")
    void officeOnly() {
        AppUser resident = user(5, "RESIDENT");

        assertThatThrownBy(() -> service.addBusiness(resident,
                new CommunityOffersService.BusinessInput("Cafe", "FOOD", null, null, null, null, null, null)))
                .isInstanceOf(UnauthorizedActionException.class);
        assertThatThrownBy(() -> service.checkVoucher(resident, "MANA-ABC"))
                .isInstanceOf(UnauthorizedActionException.class);
        assertThatThrownBy(() -> service.addBusiness(user(1, "ADMIN"),
                new CommunityOffersService.BusinessInput("Cafe", "CASINO", null, null, null, null, null, null)))
                .isInstanceOf(InvalidInputException.class);
    }

    @Test
    @DisplayName("computes society offer settlements with 3% platform commission and locks pilot commercial policy")
    void offerSettlementsAndCommercialPolicy() {
        java.time.LocalDateTime redeemedAt = java.time.LocalDateTime.of(2026, 12, 30, 12, 0);
        CoBusiness shop = CoBusiness.builder().id(2L).communityId(7L).name("Sri Udupi Kitchen").categoryCode("FOOD").active(true).build();
        CoOffer paidOffer = CoOffer.builder().id(3L).communityId(7L).businessId(2L).title("Combo Meal")
                .dealType("COMMUNITY_PRICE").originalPrice(new BigDecimal("600.00"))
                .communityPrice(new BigDecimal("500.00")).validUntil(LocalDate.now().plusDays(5)).active(true).build();

        when(claims.findByCommunityIdAndRedeemedAtIsNotNullOrderByRedeemedAtDesc(7L)).thenReturn(java.util.List.of(
                CoClaim.builder().id(11L).communityId(7L).offerId(3L).userId(5L).voucherCode("MANA-1").counterPin("123456").claimedAt(redeemedAt.minusHours(1)).redeemedAt(redeemedAt).build(),
                CoClaim.builder().id(12L).communityId(7L).offerId(3L).userId(6L).voucherCode("MANA-2").counterPin("654321").claimedAt(redeemedAt.minusHours(1)).redeemedAt(redeemedAt).build()
        ));
        when(businesses.findByCommunityIdAndActiveTrueOrderByName(7L)).thenReturn(java.util.List.of(shop));
        when(offers.findByIdAndCommunityId(3L, 7L)).thenReturn(Optional.of(paidOffer));

        java.util.List<CommunityOffersService.SettlementBatchView> batches = service.settlements(user(1, "ADMIN"));
        assertThat(batches).hasSize(1);
        CommunityOffersService.SettlementBatchView batch = batches.get(0);
        assertThat(batch.businessName()).isEqualTo("Sri Udupi Kitchen");
        assertThat(batch.totalRedemptions()).isEqualTo(2);
        assertThat(batch.grossSalesAmount()).isEqualByComparingTo("1000.00");
        assertThat(batch.totalCommissionAmount()).isEqualByComparingTo("30.00");
        assertThat(batch.netPayoutAmount()).isEqualByComparingTo("970.00");
        assertThat(batch.status()).isEqualTo("PENDING");

        CommunityOffersService.CommercialPolicyView policy = service.commercialPolicy();
        assertThat(policy.saasSubscriptionEnabled()).isTrue();
        assertThat(policy.marketplaceCommissionPct()).isEqualByComparingTo("2.00");
        assertThat(policy.groupBuyPlatformCommissionPct()).isEqualByComparingTo("3.00");
        assertThat(policy.offersCommissionPct()).isEqualByComparingTo("3.00");
        assertThat(policy.promotedListingsEnabled()).isFalse();
    }
}
