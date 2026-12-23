package com.manacommunity.api.unit.service;

import com.manacommunity.api.commerce.core.model.CommerceChannel;
import com.manacommunity.api.commerce.core.model.CommerceOrder;
import com.manacommunity.api.commerce.core.model.CommerceOrderItem;
import com.manacommunity.api.commerce.core.model.CommerceOrderStatus;
import com.manacommunity.api.commerce.core.repository.CommerceOrderItemRepository;
import com.manacommunity.api.commerce.core.repository.CommerceOrderRepository;
import com.manacommunity.api.groupbuying.dto.*;
import com.manacommunity.api.groupbuying.model.*;
import com.manacommunity.api.groupbuying.repository.*;
import com.manacommunity.api.groupbuying.service.GroupBuyPaymentConfirmationService;
import com.manacommunity.api.groupbuying.service.GroupBuyingService;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.transactioncore.adapter.GroupBuyingTransactionAdapter;
import com.manacommunity.api.transactioncore.dto.PaymentIntentResponse;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class GroupBuyingServiceTest {

    @Mock
    private GroupDealRepository dealRepository;
    @Mock
    private GroupBuyOrderRepository orderRepository;
    @Mock
    private CommunityDemandRepository demandRepository;
    @Mock
    private OrderReviewRepository reviewRepository;
    @Mock
    private OrderDisputeRepository disputeRepository;
    @Mock
    private BuyingGroupRepository buyingGroupRepository;
    @Mock
    private BuyingGroupMemberRepository buyingGroupMemberRepository;
    @Mock
    private MonthlyCommunityBasketRepository monthlyBasketRepository;
    @Mock
    private MonthlyBasketSubscriptionRepository monthlyBasketSubscriptionRepository;
    @Mock
    private GroupDealSettlementRepository settlementRepository;
    @Mock
    private CommerceOrderRepository commerceOrderRepository;
    @Mock
    private CommerceOrderItemRepository commerceOrderItemRepository;
    @Mock
    private GroupBuyPaymentConfirmationService confirmationService;
    @Mock
    private GroupBuyingTransactionAdapter transactionAdapter;

    @InjectMocks
    private GroupBuyingService groupBuyingService;

    private Community testCommunity;
    private AppUser testUser;
    private AppUser vendorUser;
    private GroupDeal testDeal;

    @BeforeEach
    void setUp() {
        testCommunity = new Community();
        testCommunity.setId(1L);
        testCommunity.setName("Prestige Palm Springs");

        testUser = new AppUser();
        testUser.setId(101L);
        testUser.setFullName("Rahul Sharma");
        testUser.setCommunity(testCommunity);

        vendorUser = AppUser.builder().id(909L).fullName("Verified Vendor")
                .email("vendor@test.com").role("VENDOR").community(testCommunity).build();

        testDeal = GroupDeal.builder()
                .title("Aashirvaad Atta 10 KG")
                .description("Whole wheat flour")
                .category("GROCERY")
                .mrp(new BigDecimal("680.00"))
                .standardPrice(new BigDecimal("640.00"))
                .currentPrice(new BigDecimal("585.00"))
                .currentTierPrice(new BigDecimal("585.00"))
                .targetQty(100)
                .committedQty(73)
                .currentParticipants(45)
                .dealStatus(DealStatus.OPEN)
                .dealEndsAt(LocalDateTime.now().plusDays(3))
                .pickupPoint("Clubhouse Ground Floor")
                .pickupDate(LocalDateTime.now().plusDays(5))
                .vendor("ITC Wholesale Direct")
                .vendorId("VND-909")
                .vendorRating(4.8)
                .vendorVerified(true)
                .pricingModel(PricingModel.THRESHOLD)
                .pricingType(PricingType.QUANTITY)
                .priceTiers(new ArrayList<>())
                .community(testCommunity)
                .build();
    }

    @Test
    void testGetDeals() {
        when(dealRepository.findByCommunityIdOrderByCreatedAtDesc(1L)).thenReturn(List.of(testDeal));

        List<GroupDealResponse> deals = groupBuyingService.getDeals(1L);

        assertNotNull(deals);
        assertEquals(1, deals.size());
        assertEquals("Aashirvaad Atta 10 KG", deals.get(0).getTitle());
    }

    @Test
    void testJoinDealSuccess() {
        when(dealRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(testDeal));
        when(commerceOrderRepository.save(any(CommerceOrder.class))).thenAnswer(invocation -> {
            CommerceOrder co = invocation.getArgument(0);
            co.setId(999L);
            return co;
        });
        when(commerceOrderItemRepository.save(any(CommerceOrderItem.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(orderRepository.save(any(GroupBuyOrder.class))).thenAnswer(invocation -> invocation.getArgument(0));

        JoinDealRequest request = new JoinDealRequest();
        request.setQuantity(2);

        GroupOrderResponse order = groupBuyingService.joinDeal(1L, testUser, request);

        assertNotNull(order);
        assertEquals(2, order.getQuantity());
        assertEquals(new BigDecimal("1170.00"), order.getTotalAmount());
        assertEquals(OrderStatus.PENDING_PAYMENT.name(), order.getStatus());
        assertEquals("INITIATED", order.getPaymentStatus());
        assertEquals(Long.valueOf(999L), order.getCommerceOrderId());
        assertEquals(2, testDeal.getReservedQty());
        assertEquals(73, testDeal.getCommittedQty());
    }

    @Test
    void testCancelPendingOrderReleasesReservation() {
        testDeal.setReservedQty(2);
        CommerceOrder co = CommerceOrder.builder()
                .id(999L)
                .orderNumber("GBO-TEST-1")
                .status(CommerceOrderStatus.PENDING)
                .build();

        GroupBuyOrder order = GroupBuyOrder.builder()
                .orderNumber("GBO-TEST-1")
                .user(testUser)
                .deal(testDeal)
                .quantity(2)
                .totalAmount(new BigDecimal("1170.00"))
                .status(OrderStatus.PENDING_PAYMENT)
                .commerceOrder(co)
                .build();

        when(orderRepository.findByOrderNumber("GBO-TEST-1")).thenReturn(Optional.of(order));
        when(orderRepository.save(any(GroupBuyOrder.class))).thenAnswer(i -> i.getArgument(0));

        OrderCancellationRequest cancelReq = new OrderCancellationRequest();
        cancelReq.setReason("Changed my mind before payment");

        GroupOrderResponse response = groupBuyingService.cancelOrder("GBO-TEST-1", testUser, cancelReq);

        assertNotNull(response);
        assertEquals(OrderStatus.CANCELLED.name(), response.getStatus());
        assertEquals(0, testDeal.getReservedQty());
        assertEquals(CommerceOrderStatus.CANCELLED, co.getStatus());
    }

    @Test
    void testProcessOrderPayment() {
        CommerceOrder co = CommerceOrder.builder().id(999L).build();
        GroupBuyOrder order = GroupBuyOrder.builder()
                .orderNumber("GBO-TEST-1")
                .user(testUser)
                .deal(testDeal)
                .quantity(2)
                .totalAmount(new BigDecimal("1170.00"))
                .status(OrderStatus.PENDING_PAYMENT)
                .commerceOrder(co)
                .build();

        when(orderRepository.findByOrderNumber("GBO-TEST-1")).thenReturn(Optional.of(order));

        OrderPaymentRequest payReq = new OrderPaymentRequest();
        payReq.setPaymentMethod("CASHFREE");
        payReq.setTransactionId("CF-TXN-123");

        org.springframework.web.server.ResponseStatusException ex = assertThrows(
                org.springframework.web.server.ResponseStatusException.class,
                () -> groupBuyingService.processOrderPayment("GBO-TEST-1", testUser, payReq));

        assertEquals(503, ex.getStatusCode().value());
        verifyNoInteractions(confirmationService);
    }

    @Test
    void testGetVendorDeals() {
        when(dealRepository.findByVendorIdOrderByCreatedAtDesc("VND-101")).thenReturn(List.of(testDeal));

        List<GroupDealResponse> deals = groupBuyingService.getVendorDeals("VND-101", 1L);

        assertNotNull(deals);
        assertEquals(1, deals.size());
        assertEquals("Aashirvaad Atta 10 KG", deals.get(0).getTitle());
    }

    @Test
    void testCreateDemand() {
        CommunityDemand demand = CommunityDemand.builder()
                .title("Organic Ghee 1L")
                .category("DAIRY")
                .description("Farm fresh A2 ghee")
                .expectedQty(1)
                .interestedResidents(1)
                .upvotesCount(1)
                .status(DemandStatus.OPEN)
                .vendorOffers(new ArrayList<>())
                .community(testCommunity)
                .createdByUser(testUser)
                .build();

        when(demandRepository.saveAndFlush(any(CommunityDemand.class))).thenReturn(demand);

        CreateDemandRequest request = new CreateDemandRequest();
        request.setTitle("Organic Ghee 1L");
        request.setCategory("DAIRY");
        request.setDescription("Farm fresh A2 ghee");
        request.setPreferredPriceMin(new BigDecimal("800.00"));
        request.setPreferredPriceMax(new BigDecimal("950.00"));
        request.setExpectedQty(1);

        DemandResponse response = groupBuyingService.createDemand(1L, testUser, request);

        assertNotNull(response);
        assertEquals("Organic Ghee 1L", response.getTitle());
        assertEquals(1, response.getInterestedResidents());
    }

    @Test
    void testCommunityBuyingPowerMetrics() {
        when(orderRepository.findByCommunityIdOrderByCreatedAtDesc(1L)).thenReturn(Collections.emptyList());
        when(dealRepository.findByCommunityIdOrderByCreatedAtDesc(1L)).thenReturn(Collections.emptyList());

        CommunitySavingsResponse savings = groupBuyingService.getCommunitySavings(1L);

        assertNotNull(savings);
        assertEquals(BigDecimal.ZERO, savings.getTotalSavedThisMonth());
        assertEquals(0, savings.getTotalOrders());
        assertEquals(0, savings.getActiveDeals());
        assertEquals(BigDecimal.ZERO, savings.getAvgSavingPerOrder());
        assertEquals(0.0, savings.getCollectiveDiscountPercent());
        assertTrue(savings.getHeroMilestoneText().contains("Verified paid group-buy savings"));
        assertNotNull(savings.getTopDealsThisMonth());
        assertTrue(savings.getTopDealsThisMonth().isEmpty());
        assertNotNull(savings.getTowerLeaderboard());
        assertTrue(savings.getTowerLeaderboard().isEmpty());
    }

    @Test
    void testVerifyPickupPass() {
        GroupBuyOrder order = GroupBuyOrder.builder()
                .deal(testDeal)
                .dealTitle("Aashirvaad Atta 10 KG")
                .quantity(2)
                .unitPrice(new BigDecimal("585.00"))
                .totalAmount(new BigDecimal("1170.00"))
                .status(OrderStatus.READY_FOR_PICKUP)
                .paymentStatus("PAID")
                .qrToken("QR-TEST-123")
                .build();

        when(orderRepository.findByQrToken("QR-TEST-123")).thenReturn(Optional.of(order));
        when(orderRepository.save(any(GroupBuyOrder.class))).thenAnswer(i -> i.getArgument(0));

        PickupVerificationRequest request = new PickupVerificationRequest();
        request.setQrToken("QR-TEST-123");

        PickupVerificationResponse response = groupBuyingService.verifyPickupPass(vendorUser, request);

        assertNotNull(response);
        assertTrue(response.isSuccess());
        assertEquals(OrderStatus.PICKED_UP.name(), response.getOrder().getStatus());
    }

    @Test
    void testJoinTowerGroupPersistsMembershipAndUpdatesCount() {
        BuyingGroup group = BuyingGroup.builder()
                .id(11L)
                .communityId(1L)
                .name("Tower A Collective")
                .tower("Tower A")
                .block("Block A")
                .leaderId(101L)
                .memberCount(5)
                .build();

        when(buyingGroupRepository.findById(11L)).thenReturn(Optional.of(group));
        when(buyingGroupMemberRepository.findByGroupIdAndUserId(11L, 101L)).thenReturn(Optional.empty());
        when(buyingGroupRepository.save(any(BuyingGroup.class))).thenAnswer(i -> i.getArgument(0));

        BuyingGroupDto dto = groupBuyingService.joinTowerGroup(11L, 1L, testUser);

        assertTrue(dto.getIsJoined());
        assertTrue(dto.getIsMember());
        assertEquals(6, dto.getMemberCount());
        verify(buyingGroupMemberRepository, times(1)).save(any(BuyingGroupMember.class));
    }

    @Test
    void testMonthlyBasketListAndJoin() {
        MonthlyCommunityBasket basket = MonthlyCommunityBasket.builder()
                .id(21L)
                .communityId(1L)
                .name("Essentials Basket")
                .mrpTotal(new BigDecimal("2500.00"))
                .groupPrice(new BigDecimal("1999.00"))
                .totalSavings(new BigDecimal("501.00"))
                .committedFamilies(10)
                .build();

        when(monthlyBasketSubscriptionRepository.findByUserIdAndCommunityId(101L, 1L)).thenReturn(Collections.emptyList());
        when(monthlyBasketRepository.findByCommunityIdOrderByCreatedAtDesc(1L)).thenReturn(List.of(basket));
        when(monthlyBasketRepository.findById(21L)).thenReturn(Optional.of(basket));
        when(monthlyBasketSubscriptionRepository.findByBasketIdAndUserId(21L, 101L)).thenReturn(Optional.empty());
        when(monthlyBasketRepository.save(any(MonthlyCommunityBasket.class))).thenAnswer(i -> i.getArgument(0));

        List<MonthlyBasketDto> baskets = groupBuyingService.getMonthlyBaskets(1L, testUser);
        assertEquals(1, baskets.size());
        assertFalse(baskets.get(0).getIsSubscribed());

        MonthlyBasketDto joined = groupBuyingService.joinMonthlyBasket(21L, 1L, testUser);
        assertTrue(joined.getIsSubscribed());
        assertEquals(11, joined.getCommittedFamilies());
        verify(monthlyBasketSubscriptionRepository, times(1)).save(any(MonthlyBasketSubscription.class));
    }

    @Test
    void testFestivalCampaignsAndBuyAgainSuggestions() {
        testDeal.setIsFestivalDeal(true);
        testDeal.setDealStatus(DealStatus.OPEN);
        testDeal.setDealEndsAt(LocalDateTime.now().plusDays(4));
        when(dealRepository.findByCommunityIdAndIsFestivalDealTrue(1L)).thenReturn(List.of(testDeal));

        List<FestivalCampaignDto> campaigns = groupBuyingService.getFestivalCampaigns(1L);
        assertEquals(1, campaigns.size());
        assertEquals("GROCERY", campaigns.get(0).getCategories().get(0).get("name"));

        GroupBuyOrder pastOrder = GroupBuyOrder.builder()
                .id(77L)
                .deal(testDeal)
                .dealTitle("Aashirvaad Atta 10 KG")
                .unitPrice(new BigDecimal("610.00"))
                .build();
        pastOrder.setCreatedAt(LocalDateTime.now().minusDays(12));
        when(orderRepository.findByUserIdOrderByCreatedAtDesc(101L)).thenReturn(List.of(pastOrder));
        when(dealRepository.findByCommunityIdOrderByCreatedAtDesc(1L)).thenReturn(List.of(testDeal));

        List<BuyAgainItemDto> suggestions = groupBuyingService.getBuyAgainSuggestions(1L, testUser);
        assertEquals(1, suggestions.size());
        assertTrue(suggestions.get(0).getIsAvailable());
        assertEquals(new BigDecimal("25.00"), suggestions.get(0).getSavings());
    }
}
