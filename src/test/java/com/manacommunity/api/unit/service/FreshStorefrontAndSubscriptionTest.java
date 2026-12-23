package com.manacommunity.api.unit.service;

import com.manacommunity.api.commerce.core.model.CommerceOrder;
import com.manacommunity.api.commerce.core.model.CommerceOrderItem;
import com.manacommunity.api.commerce.core.model.CommerceOrderStatus;
import com.manacommunity.api.commerce.core.repository.CommerceOrderItemRepository;
import com.manacommunity.api.commerce.core.repository.CommerceOrderRepository;
import com.manacommunity.api.fresh.catalog.model.FreshCategory;
import com.manacommunity.api.fresh.catalog.model.FreshProductCatalogProfile;
import com.manacommunity.api.fresh.catalog.repository.FreshProductCatalogProfileRepository;
import com.manacommunity.api.fresh.catalog.repository.FreshProductPricingRepository;
import com.manacommunity.api.fresh.city.dto.ServiceabilityResolutionDto;
import com.manacommunity.api.fresh.city.model.FreshCity;
import com.manacommunity.api.fresh.city.model.FreshFulfilmentLocation;
import com.manacommunity.api.fresh.city.model.FreshServiceZone;
import com.manacommunity.api.fresh.city.model.FulfilmentLocationType;
import com.manacommunity.api.fresh.city.repository.FreshCityRepository;
import com.manacommunity.api.fresh.city.repository.FreshFulfilmentLocationRepository;
import com.manacommunity.api.fresh.city.repository.FreshServiceZonePostalCodeRepository;
import com.manacommunity.api.fresh.city.repository.FreshServiceZoneRepository;
import com.manacommunity.api.fresh.city.service.FreshCityService;
import com.manacommunity.api.fresh.fulfilment.dto.FulfilmentGroupDto;
import com.manacommunity.api.fresh.fulfilment.service.FreshFulfilmentGroupService;
import com.manacommunity.api.fresh.fulfilment.service.FreshOrderRouterService;
import com.manacommunity.api.fresh.inventory.model.FreshProductStock;
import com.manacommunity.api.fresh.inventory.model.FreshStockReservation;
import com.manacommunity.api.fresh.inventory.repository.FreshProductStockRepository;
import com.manacommunity.api.fresh.inventory.service.FreshProductStockService;
import com.manacommunity.api.fresh.entity.FreshOrder;
import com.manacommunity.api.fresh.repository.FreshOrderRepository;
import com.manacommunity.api.fresh.subscription.model.FreshSubscription;
import com.manacommunity.api.fresh.subscription.model.FreshSubscriptionItem;
import com.manacommunity.api.fresh.subscription.repository.FreshSubscriptionPauseRepository;
import com.manacommunity.api.fresh.subscription.repository.FreshSubscriptionRepository;
import com.manacommunity.api.fresh.subscription.service.FreshSubscriptionSchedulerService;
import com.manacommunity.api.fresh.subscription.service.FreshSubscriptionService;
import com.manacommunity.api.payments.exception.InsufficientWalletBalanceException;
import com.manacommunity.api.fresh.vendor.model.FreshVendorServiceArea;
import com.manacommunity.api.fresh.vendor.repository.FreshVendorServiceAreaRepository;
import com.manacommunity.api.fresh.vendor.repository.FreshVendorServiceZoneRepository;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.payments.gateway.ManaPayGatewayService;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.vendor.commerce.model.VendorProduct;
import com.manacommunity.api.vendor.commerce.model.VendorProductVariant;
import com.manacommunity.api.vendor.commerce.repository.VendorProductRepository;
import com.manacommunity.api.vendor.commerce.repository.VendorProductVariantRepository;
import com.manacommunity.api.vendor.entity.VmsVendor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class FreshStorefrontAndSubscriptionTest {

    @Mock private VendorProductRepository vendorProductRepository;
    @Mock private VendorProductVariantRepository variantRepository;
    @Mock private FreshProductCatalogProfileRepository catalogProfileRepository;
    @Mock private FreshProductPricingRepository pricingRepository;
    @Mock private FreshVendorServiceAreaRepository serviceAreaRepository;
    @Mock private FreshVendorServiceZoneRepository serviceZoneRepository;
    @Mock private FreshProductStockRepository stockRepository;
    @Mock private FreshProductStockService stockService;
    @Mock private FreshFulfilmentGroupService fulfilmentGroupService;
    @Mock private CommerceOrderRepository commerceOrderRepository;
    @Mock private CommerceOrderItemRepository orderItemRepository;
    @Mock private CommunityRepository communityRepository;
    @Mock private ManaPayGatewayService manaPayGatewayService;
    @Mock private FreshCityService cityService;

    @InjectMocks
    private FreshOrderRouterService orderRouterService;

    @Mock private FreshSubscriptionRepository subscriptionRepository;
    @Mock private FreshSubscriptionPauseRepository pauseRepository;
    @Mock private FreshOrderRepository freshOrderRepository;
    @Mock private FreshCityRepository cityRepository;
    @Mock private FreshServiceZoneRepository zoneRepository;
    @Mock private FreshServiceZonePostalCodeRepository postalCodeRepository;
    @Mock private FreshFulfilmentLocationRepository locationRepository;

    private Community community;
    private AppUser buyer;
    private VmsVendor vendor;
    private VendorProduct product;
    private VendorProductVariant var500;
    private VendorProductVariant var1000;
    private FreshFulfilmentLocation darkStore;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(orderRouterService, "manaPayGatewayService", manaPayGatewayService);
        ReflectionTestUtils.setField(orderRouterService, "cityService", cityService);

        community = Community.builder().id(1L).name("Prestige Lakeside Habitat").build();
        buyer = AppUser.builder().id(11L).fullName("Ananya").community(community).build();
        vendor = VmsVendor.builder().id(20L).businessName("Annapoorna Batters").build();

        product = VendorProduct.builder()
                .id(100L)
                .name("Idly Batter")
                .status("ACTIVE")
                .community(community)
                .vendor(vendor)
                .build();

        var500 = VendorProductVariant.builder()
                .id(201L)
                .product(product)
                .variantName("500g Pouch")
                .sku("BAT-500")
                .packSize("500g")
                .unitOfMeasure("g")
                .mrp(new BigDecimal("55.00"))
                .vendorCost(new BigDecimal("35.00"))
                .defaultCommunityPrice(new BigDecimal("45.00"))
                .build();

        var1000 = VendorProductVariant.builder()
                .id(202L)
                .product(product)
                .variantName("1kg Pouch")
                .sku("BAT-1000")
                .packSize("1kg")
                .unitOfMeasure("kg")
                .mrp(new BigDecimal("95.00"))
                .vendorCost(new BigDecimal("60.00"))
                .defaultCommunityPrice(new BigDecimal("80.00"))
                .build();

        product.setVariants(List.of(var500, var1000));

        darkStore = FreshFulfilmentLocation.builder()
                .id(77L)
                .name("MANA Whitefield Dark Store")
                .locationType(FulfilmentLocationType.DARK_STORE)
                .build();
    }

    @Test
    @DisplayName("getUnifiedCatalog returns all product variants and summed stock")
    void catalogIncludesAllVariantsAndStock() {
        when(serviceAreaRepository.findByCommunityIdAndIsActiveTrue(1L))
                .thenReturn(List.of(FreshVendorServiceArea.builder().vendor(vendor).community(community).isActive(true).build()));
        when(communityRepository.findById(1L)).thenReturn(Optional.of(community));
        when(vendorProductRepository.findAll()).thenReturn(List.of(product));
        when(catalogProfileRepository.findByVendorProductId(100L))
                .thenReturn(Optional.of(FreshProductCatalogProfile.builder()
                        .freshCategory(FreshCategory.FRESH_BATTERS)
                        .shelfLifeHours(48)
                        .build()));
        when(pricingRepository.findActiveByProductId(100L)).thenReturn(Optional.empty());
        when(stockRepository.findBySkuId("BAT-500"))
                .thenReturn(List.of(FreshProductStock.builder().skuId("BAT-500").availableQty(new BigDecimal("10")).build()));
        when(stockRepository.findBySkuId("BAT-1000"))
                .thenReturn(List.of(FreshProductStock.builder().skuId("BAT-1000").availableQty(new BigDecimal("5")).build()));

        List<Map<String, Object>> catalog = orderRouterService.getUnifiedCatalog(1L, FreshCategory.FRESH_BATTERS, null);

        assertThat(catalog).hasSize(1);
        Map<String, Object> item = catalog.get(0);
        assertThat(item.get("availableStock")).isEqualTo(new BigDecimal("15"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> variants = (List<Map<String, Object>>) item.get("variants");
        assertThat(variants).hasSize(2);
        assertThat(variants.get(1).get("sku")).isEqualTo("BAT-1000");
        assertThat(variants.get(1).get("price")).isEqualTo(new BigDecimal("80.00"));
    }

    @Test
    @DisplayName("routeAndCheckout with WALLET debits ManaPay and marks order PAID + CONFIRMED")
    void checkoutWithWalletDebitsAndConfirms() {
        when(communityRepository.findById(1L)).thenReturn(Optional.of(community));
        when(cityService.resolveServiceability(null, 1L)).thenReturn(ServiceabilityResolutionDto.builder()
                .isServiceable(true)
                .cityName("Bengaluru")
                .allowedPaymentMethods(List.of("WALLET", "COD", "UPI"))
                .minOrderAmount(new BigDecimal("50.00"))
                .deliveryFee(new BigDecimal("25.00"))
                .freeDeliveryAbove(new BigDecimal("200.00"))
                .build());
        when(variantRepository.findBySku("BAT-1000")).thenReturn(Optional.of(var1000));
        when(stockRepository.findAvailableStockForSku(eq("BAT-1000"), any()))
                .thenReturn(List.of(FreshProductStock.builder().skuId("BAT-1000").location(darkStore).availableQty(new BigDecimal("5")).build()));
        when(stockService.reserveStock(eq(buyer), eq("BAT-1000"), eq(77L), eq(new BigDecimal("2")), isNull()))
                .thenReturn(FreshStockReservation.builder().reservationToken("RES-TEST1").build());
        when(manaPayGatewayService.initiatePayment(eq(11L), eq(1L), eq(new BigDecimal("185.00")), anyString()))
                .thenReturn("MANA-TESTPAY1");
        when(commerceOrderRepository.save(any(CommerceOrder.class))).thenAnswer(inv -> {
            CommerceOrder o = inv.getArgument(0);
            o.setId(900L);
            return o;
        });
        when(fulfilmentGroupService.splitOrderIntoFulfilmentGroups(900L)).thenReturn(List.of(new FulfilmentGroupDto()));

        Map<String, Object> result = orderRouterService.routeAndCheckout(
                buyer, 1L,
                List.of(new FreshOrderRouterService.RoutedCartItem(100L, "BAT-1000", 2)),
                "Tower A - 402", "06:00_08:00", "WALLET");

        assertThat(result.get("status")).isEqualTo("CONFIRMED");
        assertThat(result.get("paymentStatus")).isEqualTo("PAID");
        assertThat(result.get("paymentReference")).isEqualTo("MANA-TESTPAY1");
        assertThat(result.get("deliveryFee")).isEqualTo(new BigDecimal("25.00"));
        assertThat(result.get("totalAmount")).isEqualTo(new BigDecimal("185.00"));
        assertThat(result.get("paymentRequired")).isEqualTo(false);
    }

    @Test
    @DisplayName("cancelFreshOrder restores committed stock and refunds WALLET payment")
    void cancelFreshOrderReleasesStockAndRefunds() {
        CommerceOrder order = CommerceOrder.builder()
                .id(901L)
                .orderNumber("FRSH-CANCEL01")
                .channelReferenceId("MANA_FRESH")
                .buyer(buyer)
                .community(community)
                .status(CommerceOrderStatus.CONFIRMED)
                .paymentMethod("WALLET")
                .paymentStatus("PAID")
                .totalAmount(new BigDecimal("160.00"))
                .items(List.of(CommerceOrderItem.builder().sku("BAT-1000").quantity(2).build()))
                .build();
        when(commerceOrderRepository.findById(901L)).thenReturn(Optional.of(order));
        when(stockService.releaseCommittedStockForOrder(901L)).thenReturn(1);

        Map<String, Object> res = orderRouterService.cancelFreshOrder(901L, 11L, false, "Changed plan");

        assertThat(res.get("status")).isEqualTo("REFUNDED");
        assertThat(res.get("releasedStockReservations")).isEqualTo(1);
        assertThat(res.get("refunded")).isEqualTo(true);
        verify(manaPayGatewayService).refundPayment("FRSH-CANCEL01", 11L, new BigDecimal("160.00"), "Changed plan");
    }

    @Test
    @DisplayName("FreshSubscriptionService creates subscription with server price and enforces owner check")
    void subscriptionServiceCreateAndOwnership() {
        FreshSubscriptionService subService = new FreshSubscriptionService(
                subscriptionRepository, pauseRepository, vendorProductRepository, variantRepository, pricingRepository);

        when(variantRepository.findBySku("BAT-1000")).thenReturn(Optional.of(var1000));
        when(pricingRepository.findActiveByProductId(100L)).thenReturn(Optional.empty());
        when(subscriptionRepository.save(any(FreshSubscription.class))).thenAnswer(inv -> {
            FreshSubscription s = inv.getArgument(0);
            s.setId(55L);
            return s;
        });

        Map<String, Object> created = subService.createSubscription(11L, 1L,
                new FreshSubscriptionService.CreateSubscriptionInput(
                        1L, 21, "06:00_08:00", "Tower A - 402",
                        LocalDate.now().plusDays(1), null,
                        List.of(new FreshSubscriptionService.SubscriptionItemInput(100L, "BAT-1000", new BigDecimal("2"), "kg"))));

        assertThat(created.get("id")).isEqualTo(55L);
        assertThat(created.get("dailyTotalAmount")).isEqualTo(new BigDecimal("160.00"));
        assertThat(created.get("status")).isEqualTo("ACTIVE");

        FreshSubscription owned = FreshSubscription.builder().id(55L).residentId(11L).status(FreshSubscription.Status.ACTIVE).build();
        when(subscriptionRepository.findById(55L)).thenReturn(Optional.of(owned));
        assertThatThrownBy(() -> subService.pauseSubscription(55L, 999L, null, null, null))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("FreshCityService creates fulfilment location and assigns postal codes")
    void cityServiceCreatesHubAndAddsPostalCodes() {
        FreshCityService citySvc = new FreshCityService(cityRepository, zoneRepository, postalCodeRepository, communityRepository);
        ReflectionTestUtils.setField(citySvc, "locationRepository", locationRepository);

        FreshCity city = FreshCity.builder().id(1L).code("BLR").name("Bengaluru").build();
        FreshServiceZone zone = FreshServiceZone.builder().id(2L).city(city).name("East").code("BLR-EAST").build();

        when(cityRepository.findById(1L)).thenReturn(Optional.of(city));
        when(zoneRepository.findById(2L)).thenReturn(Optional.of(zone));
        when(locationRepository.save(any(FreshFulfilmentLocation.class))).thenAnswer(inv -> {
            FreshFulfilmentLocation l = inv.getArgument(0);
            l.setId(88L);
            return l;
        });
        when(postalCodeRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Map<String, Object> loc = citySvc.createFulfilmentLocation(
                1L, 2L, "Whitefield Hub", "DARK_STORE", "Main Rd", "560066", 12.97, 77.75, "Ravi", "9999999999");
        List<String> added = citySvc.addPostalCodesToZone(2L, List.of("560066", "560103"));

        assertThat(loc.get("id")).isEqualTo(88L);
        assertThat(loc.get("locationType")).isEqualTo("DARK_STORE");
        assertThat(added).containsExactly("560066", "560103");
    }

    @Test
    @DisplayName("FreshSubscriptionSchedulerService checks stock, debits wallet, skips paused/unfunded subs, and avoids duplicates")
    void subscriptionSchedulerChecksStockAndDebitsWallet() {
        FreshSubscriptionSchedulerService scheduler = new FreshSubscriptionSchedulerService(
                subscriptionRepository, pauseRepository, freshOrderRepository);
        ReflectionTestUtils.setField(scheduler, "manaPayGatewayService", manaPayGatewayService);
        ReflectionTestUtils.setField(scheduler, "vendorProductRepository", vendorProductRepository);
        ReflectionTestUtils.setField(scheduler, "stockRepository", stockRepository);

        LocalDate targetDate = LocalDate.of(2026, 12, 9); // Wednesday (bit = 4)

        FreshSubscription subActive = FreshSubscription.builder()
                .id(1L).communityId(1L).residentId(11L).status(FreshSubscription.Status.ACTIVE)
                .deliveryDaysMask(127).deliveryAddress("Tower A - 402").deliverySlot("06:00_08:00")
                .build();
        subActive.setItems(List.of(FreshSubscriptionItem.builder()
                .subscription(subActive).vendorProductId(100L).quantity(new BigDecimal("2")).unitPrice(new BigDecimal("80.00"))
                .build()));
        subActive.setLastSkippedOn(targetDate.minusDays(1)); // skipped yesterday; delivered today
        subActive.setLastSkipReason("LOW_BALANCE");

        FreshSubscription subPaused = FreshSubscription.builder()
                .id(2L).communityId(1L).residentId(12L).status(FreshSubscription.Status.ACTIVE)
                .deliveryDaysMask(127).deliveryAddress("Tower B - 101").deliverySlot("06:00_08:00")
                .build();

        FreshSubscription subUnfunded = FreshSubscription.builder()
                .id(3L).communityId(1L).residentId(13L).status(FreshSubscription.Status.ACTIVE)
                .deliveryDaysMask(127).deliveryAddress("Tower C - 303").deliverySlot("06:00_08:00")
                .build();
        subUnfunded.setItems(List.of(FreshSubscriptionItem.builder()
                .subscription(subUnfunded).vendorProductId(100L).quantity(new BigDecimal("1")).unitPrice(new BigDecimal("80.00"))
                .build()));

        when(pauseRepository.findPausedSubscriptionIdsForDate(targetDate)).thenReturn(List.of(2L));
        when(subscriptionRepository.findByCommunityIdAndStatus(1L, FreshSubscription.Status.ACTIVE))
                .thenReturn(List.of(subActive, subPaused, subUnfunded));
        when(subscriptionRepository.findByIdForUpdate(anyLong())).thenAnswer(inv -> java.util.stream.Stream
                .of(subActive, subPaused, subUnfunded).filter(x -> x.getId().equals(inv.getArgument(0))).findFirst());
        when(freshOrderRepository.findByResidentIdOrderByCreatedAtDesc(anyLong())).thenReturn(List.of());
        when(vendorProductRepository.findById(100L)).thenReturn(Optional.of(product));
        when(stockRepository.findBySkuId("BAT-500"))
                .thenReturn(List.of(FreshProductStock.builder().skuId("BAT-500").availableQty(new BigDecimal("5")).build()));
        when(stockRepository.findBySkuId("BAT-1000")).thenReturn(List.of());
        when(manaPayGatewayService.initiatePayment(eq(11L), eq(1L), eq(new BigDecimal("160.00")), anyString()))
                .thenReturn("MANA-SUB-OK");
        when(manaPayGatewayService.initiatePayment(eq(13L), eq(1L), eq(new BigDecimal("80.00")), anyString()))
                .thenThrow(new InsufficientWalletBalanceException("Low balance"));
        when(freshOrderRepository.save(any(FreshOrder.class))).thenAnswer(inv -> inv.getArgument(0));

        com.manacommunity.api.commerce.core.service.CommerceNotificationService notices =
                mock(com.manacommunity.api.commerce.core.service.CommerceNotificationService.class);
        ReflectionTestUtils.setField(scheduler, "notificationService", notices);

        int generated = scheduler.generateForCommunity(1L, targetDate);

        assertThat(generated).isEqualTo(1);
        verify(freshOrderRepository, times(1)).save(argThat(o ->
                o.getResidentId().equals(11L)
                        && o.getTotalAmount().compareTo(new BigDecimal("160.00")) == 0
                        && o.getNotes().contains("WalletRef: MANA-SUB-OK")));

        // The unfunded resident is told, and the app can show the skip.
        assertThat(subUnfunded.getLastSkippedOn()).isEqualTo(targetDate);
        assertThat(subUnfunded.getLastSkipReason()).isEqualTo("LOW_BALANCE");
        verify(notices).notifyFreshSubscriptionSkipped(13L, 1L, 3L, targetDate, "LOW_BALANCE", new BigDecimal("80.00"));
        // A delivered subscription no longer shows yesterday's skip.
        assertThat(subActive.getLastSkippedOn()).isNull();
        assertThat(subActive.getLastSkipReason()).isNull();

        // Running the day again does not tell the resident twice.
        scheduler.generateForCommunity(1L, targetDate);
        verify(notices, times(1)).notifyFreshSubscriptionSkipped(eq(13L), anyLong(), anyLong(), any(), anyString(), any());
    }

    @Test
    @DisplayName("FreshSubscriptionSchedulerService skips subscription when tracked SKU stock is insufficient")
    void subscriptionSchedulerSkipsWhenOutOfStock() {
        FreshSubscriptionSchedulerService scheduler = new FreshSubscriptionSchedulerService(
                subscriptionRepository, pauseRepository, freshOrderRepository);
        ReflectionTestUtils.setField(scheduler, "manaPayGatewayService", manaPayGatewayService);
        ReflectionTestUtils.setField(scheduler, "vendorProductRepository", vendorProductRepository);
        ReflectionTestUtils.setField(scheduler, "stockRepository", stockRepository);

        LocalDate targetDate = LocalDate.of(2026, 12, 9);
        FreshSubscription sub = FreshSubscription.builder()
                .id(10L).communityId(1L).residentId(11L).status(FreshSubscription.Status.ACTIVE)
                .deliveryDaysMask(127).deliveryAddress("Tower A - 402").deliverySlot("06:00_08:00")
                .build();
        sub.setItems(List.of(FreshSubscriptionItem.builder()
                .subscription(sub).vendorProductId(100L).quantity(new BigDecimal("10")).unitPrice(new BigDecimal("80.00"))
                .build()));

        when(pauseRepository.findPausedSubscriptionIdsForDate(targetDate)).thenReturn(List.of());
        when(subscriptionRepository.findByCommunityIdAndStatus(1L, FreshSubscription.Status.ACTIVE)).thenReturn(List.of(sub));
        when(subscriptionRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(sub));
        when(freshOrderRepository.findByResidentIdOrderByCreatedAtDesc(11L)).thenReturn(List.of());
        when(vendorProductRepository.findById(100L)).thenReturn(Optional.of(product));
        when(stockRepository.findBySkuId("BAT-500"))
                .thenReturn(List.of(FreshProductStock.builder().skuId("BAT-500").availableQty(new BigDecimal("2")).build()));
        when(stockRepository.findBySkuId("BAT-1000")).thenReturn(List.of());

        com.manacommunity.api.commerce.core.service.CommerceNotificationService notices =
                mock(com.manacommunity.api.commerce.core.service.CommerceNotificationService.class);
        ReflectionTestUtils.setField(scheduler, "notificationService", notices);

        int generated = scheduler.generateForCommunity(1L, targetDate);

        assertThat(generated).isEqualTo(0);
        verify(manaPayGatewayService, never()).initiatePayment(anyLong(), anyLong(), any(), anyString());
        verify(freshOrderRepository, never()).save(any());
        assertThat(sub.getLastSkipReason()).isEqualTo("OUT_OF_STOCK");
        verify(notices).notifyFreshSubscriptionSkipped(11L, 1L, 10L, targetDate, "OUT_OF_STOCK", null);
    }

    @Test
    @DisplayName("A second run for the same day (another server, or a manual run) does not charge again")
    void aSecondRunForTheSameDayDoesNotChargeAgain() {
        FreshSubscriptionSchedulerService scheduler = new FreshSubscriptionSchedulerService(
                subscriptionRepository, pauseRepository, freshOrderRepository);
        ReflectionTestUtils.setField(scheduler, "manaPayGatewayService", manaPayGatewayService);

        LocalDate day = LocalDate.of(2026, 12, 9);
        FreshSubscription sub = FreshSubscription.builder()
                .id(20L).communityId(1L).residentId(21L).status(FreshSubscription.Status.ACTIVE)
                .deliveryDaysMask(127).deliveryAddress("Tower A - 101").deliverySlot("06:00_08:00").build();
        sub.setItems(List.of(FreshSubscriptionItem.builder().subscription(sub).vendorProductId(100L)
                .quantity(new BigDecimal("1")).unitPrice(new BigDecimal("50.00")).build()));

        List<FreshOrder> saved = new ArrayList<>();
        when(pauseRepository.findPausedSubscriptionIdsForDate(day)).thenReturn(List.of());
        when(subscriptionRepository.findByCommunityIdAndStatus(1L, FreshSubscription.Status.ACTIVE)).thenReturn(List.of(sub));
        when(subscriptionRepository.findByIdForUpdate(20L)).thenReturn(Optional.of(sub));
        when(freshOrderRepository.findByResidentIdOrderByCreatedAtDesc(21L)).thenAnswer(inv -> List.copyOf(saved));
        when(freshOrderRepository.save(any(FreshOrder.class))).thenAnswer(inv -> {
            saved.add(inv.getArgument(0));
            return inv.getArgument(0);
        });
        when(manaPayGatewayService.initiatePayment(eq(21L), eq(1L), any(), anyString())).thenReturn("MANA-ONCE");

        assertThat(scheduler.generateForCommunity(1L, day)).isEqualTo(1);
        assertThat(scheduler.generateForCommunity(1L, day)).isEqualTo(0);

        verify(manaPayGatewayService, times(1)).initiatePayment(eq(21L), eq(1L), any(), anyString());
        verify(subscriptionRepository, times(2)).findByIdForUpdate(20L); // each run takes the row lock first
    }

    @Test
    @DisplayName("The 05:00 job runs only on the server that holds the cluster lease")
    void theDailyJobRunsOnlyUnderTheClusterLease() {
        FreshSubscriptionSchedulerService service = mock(FreshSubscriptionSchedulerService.class);
        com.manacommunity.api.common.lock.DistributedJobLockService locks =
                mock(com.manacommunity.api.common.lock.DistributedJobLockService.class);
        when(locks.executeWithLock(eq("fresh_subscription_daily_orders"), any(), any())).thenReturn(false);

        new com.manacommunity.api.fresh.subscription.scheduler.FreshSubscriptionScheduler(service, locks)
                .runDailySubscriptionOrders();

        verify(service, never()).generateDailyOrders();
    }
}
