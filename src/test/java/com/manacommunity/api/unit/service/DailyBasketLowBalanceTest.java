package com.manacommunity.api.unit.service;

import com.manacommunity.api.commerce.core.model.CommerceOrder;
import com.manacommunity.api.commerce.core.model.CommerceOrderStatus;
import com.manacommunity.api.commerce.core.model.CommerceWallet;
import com.manacommunity.api.commerce.core.repository.CommerceOrderRepository;
import com.manacommunity.api.commerce.core.repository.CommerceWalletRepository;
import com.manacommunity.api.commerce.core.repository.CommerceWalletTransactionRepository;
import com.manacommunity.api.commerce.core.service.CommerceNotificationService;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.freshkitchen.dto.DeliveryPassDto;
import com.manacommunity.api.freshkitchen.dto.HandoverVerifyRequest;
import com.manacommunity.api.freshkitchen.model.DailyBasket;
import com.manacommunity.api.freshkitchen.model.DailyBasketItem;
import com.manacommunity.api.freshkitchen.repository.DailyBasketItemRepository;
import com.manacommunity.api.freshkitchen.repository.DailyBasketRepository;
import com.manacommunity.api.freshkitchen.repository.FreshFoodProductConfigRepository;
import com.manacommunity.api.freshkitchen.service.DailyBasketService;
import com.manacommunity.api.freshkitchen.service.VendorProductionCapacityService;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** A daily basket the wallet cannot cover must be neither delivered free nor silent. */
@ExtendWith(MockitoExtension.class)
class DailyBasketLowBalanceTest {

    @Mock private DailyBasketRepository basketRepository;
    @Mock private DailyBasketItemRepository basketItemRepository;
    @Mock private FreshFoodProductConfigRepository productConfigRepository;
    @Mock private AppUserRepository userRepository;
    @Mock private CommunityRepository communityRepository;
    @Mock private CommerceOrderRepository commerceOrderRepository;
    @Mock private CommerceWalletRepository commerceWalletRepository;
    @Mock private CommerceWalletTransactionRepository commerceWalletTransactionRepository;
    @Mock private VendorProductionCapacityService capacityService;
    @Mock private CommerceNotificationService notificationService;

    @InjectMocks private DailyBasketService dailyBasketService;

    private final LocalDate tomorrow = LocalDate.now().plusDays(1);
    private AppUser resident;
    private Community community;
    private DailyBasket basket;

    @BeforeEach
    void setUp() {
        resident = new AppUser();
        resident.setId(101L);
        community = new Community();
        community.setId(7L);

        DailyBasketItem item = new DailyBasketItem();
        item.setId(10L);
        item.setProductId("BATTER-1KG");
        item.setProductName("Idli batter 1 kg");
        item.setQuantity(2);
        item.setUnitPrice(new BigDecimal("60.00"));
        item.setIsActive(true);
        item.setMon(true); item.setTue(true); item.setWed(true); item.setThu(true);
        item.setFri(true); item.setSat(true); item.setSun(true);

        basket = new DailyBasket();
        basket.setId(1L);
        basket.setUser(resident);
        basket.setCommunity(community);
        basket.setIsActive(true);
        basket.setDeliverySlot("06:00 AM - 07:30 AM");
        basket.setItems(List.of(item));
    }

    private CommerceWallet wallet(String balance) {
        CommerceWallet w = new CommerceWallet();
        w.setBalance(new BigDecimal(balance));
        return w;
    }

    private CommerceOrder generateWithWallet(String balance) {
        when(basketRepository.findByIsActiveTrue()).thenReturn(List.of(basket));
        when(commerceOrderRepository.findByOrderNumber(anyString())).thenReturn(Optional.empty());
        when(commerceWalletRepository.findByUserIdAndCommunityIdWithLock(101L, 7L)).thenReturn(Optional.of(wallet(balance)));
        when(commerceOrderRepository.save(any(CommerceOrder.class))).thenAnswer(inv -> inv.getArgument(0));

        assertEquals(1, dailyBasketService.generateDailyOrders(tomorrow));
        ArgumentCaptor<CommerceOrder> saved = ArgumentCaptor.forClass(CommerceOrder.class);
        verify(commerceOrderRepository).save(saved.capture());
        return saved.getValue();
    }

    @Test
    void anUnpaidBasketIsNotConfirmedAndTheResidentIsTold() {
        CommerceOrder order = generateWithWallet("50.00"); // basket costs 120

        assertEquals(CommerceOrderStatus.PENDING, order.getStatus());
        assertEquals("PENDING_PAYMENT", order.getPaymentStatus());
        assertEquals(0, new BigDecimal("120.00").compareTo(order.getTotalAmount()));
        verify(notificationService).notifyDailyBasketUnpaid(order);
        verify(notificationService, never()).notifyOrderConfirmed(any());
        verify(commerceWalletTransactionRepository, never()).save(any());
    }

    @Test
    void aCoveredBasketIsPaidAndConfirmed() {
        CommerceOrder order = generateWithWallet("500.00");

        assertEquals(CommerceOrderStatus.CONFIRMED, order.getStatus());
        assertEquals("PAID", order.getPaymentStatus());
        verify(notificationService).notifyOrderConfirmed(order);
        verify(notificationService, never()).notifyDailyBasketUnpaid(any());
    }

    private CommerceOrder unpaidOrder(LocalDate date) {
        return CommerceOrder.builder()
                .id(9022L).orderNumber("DB-UNPAID-1").buyer(resident).community(community)
                .status(CommerceOrderStatus.PENDING).paymentStatus("PENDING_PAYMENT")
                .handoverOtp("481923").qrToken("TKN-DB-1-X")
                .estimatedDeliveryDate(date).totalAmount(new BigDecimal("120.00"))
                .items(new ArrayList<>(List.of(com.manacommunity.api.commerce.core.model.CommerceOrderItem.builder()
                        .productId("BATTER-1KG").quantity(2).unitPrice(new BigDecimal("60.00")).build())))
                .build();
    }

    @Test
    void dispatchCancelsWhatIsStillUnpaidAndSaysSo() {
        LocalDate today = LocalDate.now();
        CommerceOrder unpaid = unpaidOrder(today);
        when(commerceOrderRepository.findAll()).thenReturn(List.of(unpaid));
        when(commerceOrderRepository.save(any(CommerceOrder.class))).thenAnswer(inv -> inv.getArgument(0));

        int dispatched = dailyBasketService.dispatchMorningOrders(today);

        assertEquals(0, dispatched);
        assertEquals(CommerceOrderStatus.CANCELLED, unpaid.getStatus());
        verify(notificationService, never()).notifyMorningOutForDeliveryWithPin(any());
        verify(notificationService).notifyDailyBasketNotDelivered(unpaid);
        verify(capacityService).releaseAnyCapacity("BATTER-1KG", today, 2); // the kitchen gets the slot back
    }

    @Test
    void anUnpaidBasketCannotBeHandedOverEvenWithTheRightCode() {
        CommerceOrder unpaid = unpaidOrder(LocalDate.now());
        when(commerceOrderRepository.findByOrderNumber("DB-UNPAID-1")).thenReturn(Optional.of(unpaid));

        InvalidInputException ex = assertThrows(InvalidInputException.class, () ->
                dailyBasketService.verifyDeliveryHandover(HandoverVerifyRequest.builder()
                        .orderNumber("DB-UNPAID-1").handoverOtp("481923").build()));

        assertTrue(ex.getMessage().contains("not paid"));
        verify(commerceOrderRepository, never()).save(any());
    }

    @Test
    void theDeliveryPassHidesTheHandoverCodeUntilPaid() {
        CommerceOrder unpaid = unpaidOrder(tomorrow);
        when(commerceOrderRepository.findByBuyerIdOrderByCreatedAtDesc(101L)).thenReturn(List.of(unpaid));

        // Asked for today's pass at 10:30 PM: tomorrow's unpaid basket is what needs attention.
        DeliveryPassDto pass = dailyBasketService.getTodayDeliveryPass(101L, 7L, LocalDate.now());

        assertNotNull(pass);
        assertEquals("PENDING_PAYMENT", pass.getPaymentStatus());
        assertEquals(9022L, pass.getOrderId());
        assertNull(pass.getHandoverOtp());
        assertNull(pass.getQrToken());
    }

    @Test
    void theEveningReminderWarnsWhenTheWalletWillNotCoverTomorrow() {
        when(basketRepository.findByIsActiveTrue()).thenReturn(List.of(basket));
        when(commerceWalletRepository.findByUserIdAndCommunityId(101L, 7L)).thenReturn(Optional.of(wallet("50.00")));

        dailyBasketService.sendNightlyCutoffReminders(tomorrow);

        verify(notificationService).notifyDailyBasketLowBalance(eq(101L), eq(7L),
                argThat(d -> d.compareTo(new BigDecimal("120.00")) == 0),
                argThat(b -> b.compareTo(new BigDecimal("50.00")) == 0));
        verify(notificationService, never()).notifyNightlyBasketCutoffReminder(any(), any());
    }
}
