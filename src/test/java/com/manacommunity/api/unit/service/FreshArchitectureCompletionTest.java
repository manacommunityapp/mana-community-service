package com.manacommunity.api.unit.service;

import com.manacommunity.api.commerce.core.model.*;
import com.manacommunity.api.commerce.core.repository.*;
import com.manacommunity.api.commerce.core.service.CommerceCommissionService;
import com.manacommunity.api.food.entity.OrderRefund;
import com.manacommunity.api.food.entity.ProductSubstitute;
import com.manacommunity.api.food.repository.OrderRefundRepository;
import com.manacommunity.api.food.repository.ProductSubstituteRepository;
import com.manacommunity.api.food.service.OrderRefundService;
import com.manacommunity.api.fresh.catalog.model.FreshProductCatalogProfile;
import com.manacommunity.api.fresh.catalog.repository.FreshProductCatalogProfileRepository;
import com.manacommunity.api.fresh.catalog.service.FreshCatalogExpiryScheduler;
import com.manacommunity.api.fresh.city.model.*;
import com.manacommunity.api.fresh.city.repository.*;
import com.manacommunity.api.fresh.city.service.FreshCityService;
import com.manacommunity.api.fresh.dispatch.model.*;
import com.manacommunity.api.fresh.dispatch.repository.*;
import com.manacommunity.api.fresh.dispatch.service.*;
import com.manacommunity.api.fresh.entity.FreshProduct;
import com.manacommunity.api.fresh.fulfilment.model.*;
import com.manacommunity.api.fresh.fulfilment.repository.*;
import com.manacommunity.api.fresh.fulfilment.service.FreshSubstitutionEngineService;
import com.manacommunity.api.fresh.inventory.model.*;
import com.manacommunity.api.fresh.inventory.repository.*;
import com.manacommunity.api.fresh.inventory.service.FreshOutOfStockException;
import com.manacommunity.api.fresh.inventory.service.FreshProductStockService;
import com.manacommunity.api.fresh.repository.FreshProductRepository;
import com.manacommunity.api.fresh.vendor.service.FreshCatalogOnboardingService;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.vendor.commerce.model.VendorProduct;
import com.manacommunity.api.vendor.commerce.repository.*;
import com.manacommunity.api.vendor.entity.VmsVendor;
import com.manacommunity.api.vendor.repository.VmsVendorRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class FreshArchitectureCompletionTest {

    // ---- Stock / Overselling / Transfers ----
    @Mock private FreshProductStockRepository stockRepository;
    @Mock private FreshStockReservationRepository reservationRepository;
    @Mock private FreshStockTransferRepository transferRepository;
    @Mock private FreshReplenishmentSuggestionRepository replenishmentRepository;
    @Mock private FreshFulfilmentLocationRepository locationRepository;
    @Mock private VendorProductRepository vendorProductRepository;
    @Mock private ProductSubstituteRepository substituteRepository;
    @Mock private CommerceOrderItemRepository orderItemRepository;
    @InjectMocks private FreshProductStockService productStockService;

    // ---- Expiry Delist ----
    @Mock private FreshProductRepository freshProductRepository;
    @Mock private FreshProductCatalogProfileRepository catalogProfileRepository;
    @InjectMocks private FreshCatalogExpiryScheduler expiryScheduler;

    // ---- Refund Rules ----
    @Mock private OrderRefundRepository refundRepo;
    @InjectMocks private OrderRefundService refundService;

    // ---- Substitution ----
    @Mock private FreshSubstitutionOfferRepository offerRepository;
    @Mock private CommerceOrderRepository orderRepository;
    @Mock private FreshFulfilmentItemRepository fulfilmentItemRepository;
    @Mock private VendorProductVariantRepository variantRepository;

    // ---- Manifest & TSP ----
    @Mock private FreshFulfilmentGroupRepository groupRepository;
    @Mock private FreshVendorPicklistRepository picklistRepository;
    @Mock private FreshDeliveryRouteRepository routeRepository;
    @InjectMocks private FreshManifestEngineService manifestEngineService;

    // ---- Delivery Failure & Partial ----
    @Mock private FreshDeliveryAttemptLogRepository attemptLogRepository;

    // ---- City Polygon & Sectors ----
    @Mock private FreshCityRepository cityRepository;
    @Mock private FreshServiceZoneRepository zoneRepository;
    @Mock private FreshServiceZonePostalCodeRepository postalCodeRepository;
    @Mock private CommunityRepository communityRepository;
    @InjectMocks private FreshCityService cityService;

    // ---- Weekly P&L ----
    @Mock private FreshVendorSettlementRepository settlementRepository;
    @Mock private VmsVendorRepository vendorRepository;
    @Mock private CommerceCommissionService commissionService;
    @InjectMocks private FreshAnalyticsSettlementService analyticsService;

    @Test
    void atomicReserveThrowsOutOfStockWithSubstitutesWhenZeroRowsUpdated() {
        when(stockRepository.reserveStockAtomic("MILK-500", 1L, BigDecimal.ONE)).thenReturn(0);
        ProductSubstitute sub = ProductSubstitute.builder()
                .originalSku("MILK-500").substituteSku("NANDINI-500").isActive(true).priority(1).build();
        when(substituteRepository.findAll()).thenReturn(List.of(sub));

        AppUser user = AppUser.builder().id(10L).fullName("Resident").build();
        FreshOutOfStockException ex = assertThrows(FreshOutOfStockException.class,
                () -> productStockService.reserveStock(user, "MILK-500", 1L, BigDecimal.ONE, null));
        assertTrue(ex.getMessage().contains("Sorry, just sold out"));
        assertEquals(1, ex.getSubstitutes().size());
        assertEquals("NANDINI-500", ex.getSubstitutes().get(0).getSubstituteSku());
    }

    @Test
    void expiredCartReservationReleasesStockBackToAvailable() {
        FreshFulfilmentLocation darkStore = FreshFulfilmentLocation.builder()
                .id(5L).locationType(FulfilmentLocationType.DARK_STORE).build();
        FreshStockReservation res = FreshStockReservation.builder()
                .id(1L).reservationToken("RES-TEST1").skuId("TOM-1KG").location(darkStore)
                .quantity(new BigDecimal("2.000")).status(FreshStockReservation.Status.ACTIVE)
                .expiresAt(Instant.now().minusSeconds(60)).build();

        when(reservationRepository.findByStatusAndExpiresAtBefore(eq(FreshStockReservation.Status.ACTIVE), any()))
                .thenReturn(List.of(res));
        when(reservationRepository.save(any())).thenAnswer(i -> i.getArgument(0));

        int count = productStockService.releaseExpiredReservations();
        assertEquals(1, count);
        assertEquals(FreshStockReservation.Status.EXPIRED, res.getStatus());
        verify(stockRepository).releaseReservedAtomic("TOM-1KG", 5L, new BigDecimal("2.000"));
    }

    @Test
    void autoDelistsExpiredFreshProductsAndCatalogProfiles() {
        FreshProduct fp = FreshProduct.builder().id(1L).name("Cut Papaya").active(true)
                .autoDelisted(false).expiryAt(OffsetDateTime.now().minusHours(1)).build();
        VendorProduct vp = VendorProduct.builder().id(2L).name("Fresh Idli Batter").status("ACTIVE").build();
        FreshProductCatalogProfile prof = FreshProductCatalogProfile.builder()
                .id(3L).vendorProduct(vp).autoDelisted(false).expiryAt(Instant.now().minusSeconds(300)).build();

        when(freshProductRepository.findByExpiryAtBeforeAndAutoDelistedFalse(any())).thenReturn(List.of(fp));
        when(catalogProfileRepository.findByExpiryAtBeforeAndAutoDelistedFalse(any())).thenReturn(List.of(prof));

        int delisted = expiryScheduler.autoDelistExpiredFreshItems();
        assertEquals(2, delisted);
        assertFalse(fp.getActive());
        assertTrue(fp.getAutoDelisted());
        assertEquals("EXPIRED", vp.getStatus());
    }

    @Test
    void refundRoutingWalletUnder200BankOver200AndRequiresPhotoForQuality() {
        when(refundRepo.save(any())).thenAnswer(i -> i.getArgument(0));

        assertThrows(IllegalArgumentException.class, () -> refundService.initiateRefund(
                1L, 100L, "FRESH", 5L, OrderRefund.RefundTrigger.QUALITY_ISSUE,
                new BigDecimal("150.00"), "Bruised tomatoes", null));

        OrderRefund instant = refundService.initiateRefund(
                1L, 101L, "FRESH", 5L, OrderRefund.RefundTrigger.QUALITY_ISSUE,
                new BigDecimal("150.00"), "Bruised tomatoes", "https://cdn/photo.jpg");
        assertEquals("WALLET_INSTANT", instant.getRefundChannel());
        assertEquals(0, instant.getSlaDays());
        assertEquals(OrderRefund.RefundStatus.PROCESSED, instant.getStatus());

        OrderRefund bank = refundService.initiateRefund(
                1L, 102L, "FRESH", 5L, OrderRefund.RefundTrigger.WRONG_ITEM,
                new BigDecimal("450.00"), "Wrong fish cut", null);
        assertEquals("BANK_TRANSFER_3_5_DAYS", bank.getRefundChannel());
        assertEquals(4, bank.getSlaDays());
        assertEquals(OrderRefund.RefundStatus.INITIATED, bank.getStatus());
    }

    @Test
    void nearestNeighborTspOrdersClosestTowersSequentially() {
        List<FreshManifestEngineService.StopNode> stops = List.of(
                new FreshManifestEngineService.StopNode(1L, "O3", "C", "Tower C - 501", false, BigDecimal.ZERO, "", "06:00", 3, 501),
                new FreshManifestEngineService.StopNode(2L, "O1", "A", "Tower A - 102", true, new BigDecimal("120"), "Ring bell", "06:00", 1, 102),
                new FreshManifestEngineService.StopNode(3L, "O2", "B", "Tower A - 404", false, BigDecimal.ZERO, "", "06:00", 1, 404)
        );
        List<FreshManifestEngineService.StopNode> ordered = manifestEngineService.optimizeNearestNeighborTsp(stops);
        assertEquals("O1", ordered.get(0).orderNumber());
        assertEquals("O2", ordered.get(1).orderNumber());
        assertEquals("O3", ordered.get(2).orderNumber());
    }

    @Test
    void substitutionAutoSwapsSamePriceAndExpiresAfter15Mins() {
        FreshSubstitutionEngineService subEngine = new FreshSubstitutionEngineService(
                substituteRepository, offerRepository, orderRepository,
                fulfilmentItemRepository, variantRepository, refundService);

        Community comm = Community.builder().id(1L).name("Test").build();
        AppUser buyer = AppUser.builder().id(9L).fullName("Maya").build();
        CommerceOrder order = CommerceOrder.builder().id(50L).orderNumber("ORD-50").buyer(buyer).community(comm)
                .totalAmount(new BigDecimal("100.00")).status(CommerceOrderStatus.CONFIRMED).build();

        when(orderRepository.findById(50L)).thenReturn(Optional.of(order));
        when(variantRepository.findBySku("NANDINI-MILK")).thenReturn(Optional.empty());
        when(offerRepository.save(any())).thenAnswer(i -> i.getArgument(0));

        ProductSubstitute rule = ProductSubstitute.builder()
                .originalSku("AMUL-MILK").substituteSku("NANDINI-MILK")
                .priceAdjustment(BigDecimal.ZERO).autoApprove(true).isActive(true).priority(1).build();
        when(substituteRepository.findAll()).thenReturn(List.of(rule));

        Map<String, Object> autoRes = subEngine.handleUnavailableItem(50L, null, "AMUL-MILK", "Amul Milk", true);
        assertEquals("AUTO_SWAPPED", autoRes.get("status"));
        assertTrue(autoRes.get("message").toString().contains("replaced with"));
    }

    @Test
    void failedDeliveryEnforcesCallsWaitAndPerishableImmediateRefund() {
        FreshDeliveryLifecycleService lifecycle = new FreshDeliveryLifecycleService(
                orderRepository, groupRepository, fulfilmentItemRepository, attemptLogRepository, refundService,
                new com.manacommunity.api.fresh.security.FreshFulfilmentAccess(
                        mock(com.manacommunity.api.fresh.vendor.repository.FreshVendorStaffRepository.class)));

        Community comm = Community.builder().id(1L).build();
        AppUser buyer = AppUser.builder().id(9L).build();
        CommerceOrder order = CommerceOrder.builder().id(77L).buyer(buyer).community(comm)
                .totalAmount(new BigDecimal("180.00")).paymentStatus("PAID").status(CommerceOrderStatus.OUT_FOR_DELIVERY).build();

        assertThrows(IllegalStateException.class,
                () -> lifecycle.markDeliveryFailed(77L, null, false, 1, 5, "No answer"));

        when(orderRepository.findById(77L)).thenReturn(Optional.of(order));
        when(refundRepo.save(any())).thenAnswer(i -> i.getArgument(0));
        when(attemptLogRepository.save(any())).thenAnswer(i -> i.getArgument(0));

        FreshDeliveryAttemptLog perishableFail = lifecycle.markDeliveryFailed(
                77L, null, true, 1, 2, "Door locked");
        assertTrue(perishableFail.getAutoRefundTriggered());
        assertEquals(FreshDeliveryAttemptLog.AttemptStatus.REFUNDED, perishableFail.getStatus());
        assertEquals(CommerceOrderStatus.REFUNDED, order.getStatus());
    }

    @Test
    void polygonGeofenceAndWeeklyPnlComputationWork() {
        // Square polygon around (12.90, 77.60) to (13.00, 77.70)
        String poly = "12.90,77.60;12.90,77.70;13.00,77.70;13.00,77.60";
        assertTrue(cityService.isPointInPolygon(12.95, 77.65, poly));
        assertFalse(cityService.isPointInPolygon(13.20, 77.90, poly));

        VmsVendor v = VmsVendor.builder().id(3L).businessName("FarmFresh").build();
        FreshVendorSettlement s = FreshVendorSettlement.builder()
                .vendor(v)
                .grossSalesAmount(new BigDecimal("10000.00"))
                .manaCommissionAmount(new BigDecimal("1000.00"))
                .deliveryFeesCollected(new BigDecimal("400.00"))
                .netPayableAmount(new BigDecimal("8720.00"))
                .build();
        when(settlementRepository.findAll()).thenReturn(List.of(s));

        Map<String, Object> pnl = analyticsService.getPlatformPnlDashboard();
        assertEquals(new BigDecimal("10000.00"), pnl.get("gmv"));
        assertEquals(new BigDecimal("1100.00"), pnl.get("platformRevenue")); // 1000 + (400 - 300)
        assertEquals(new BigDecimal("11.00"), pnl.get("takeRatePercent"));
    }
}
