package com.manacommunity.api.fresh.subscription.service;

import com.manacommunity.api.fresh.entity.FreshOrder;
import com.manacommunity.api.fresh.entity.FreshOrderItem;
import com.manacommunity.api.fresh.inventory.model.FreshProductStock;
import com.manacommunity.api.fresh.inventory.repository.FreshProductStockRepository;
import com.manacommunity.api.fresh.repository.FreshOrderRepository;
import com.manacommunity.api.fresh.subscription.model.FreshSubscription;
import com.manacommunity.api.fresh.subscription.model.FreshSubscriptionItem;
import com.manacommunity.api.fresh.subscription.repository.FreshSubscriptionPauseRepository;
import com.manacommunity.api.fresh.subscription.repository.FreshSubscriptionRepository;
import com.manacommunity.api.payments.exception.InsufficientWalletBalanceException;
import com.manacommunity.api.payments.gateway.ManaPayGatewayService;
import com.manacommunity.api.vendor.commerce.model.VendorProduct;
import com.manacommunity.api.vendor.commerce.model.VendorProductVariant;
import com.manacommunity.api.vendor.commerce.repository.VendorProductRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class FreshSubscriptionSchedulerService {

    private final FreshSubscriptionRepository subscriptionRepository;
    private final FreshSubscriptionPauseRepository pauseRepository;
    private final FreshOrderRepository orderRepository;

    @Autowired(required = false)
    private ManaPayGatewayService manaPayGatewayService;

    @Autowired(required = false)
    private VendorProductRepository vendorProductRepository;

    @Autowired(required = false)
    private FreshProductStockRepository stockRepository;

    @Autowired(required = false)
    private com.manacommunity.api.commerce.core.service.CommerceNotificationService notificationService;

    /**
     * Run at 05:00 by {@link com.manacommunity.api.fresh.subscription.scheduler.FreshSubscriptionScheduler},
     * under a cluster lock. For each active subscription whose delivery-days bitmask includes today and that
     * is not on vacation pause, charges the wallet and generates a confirmed FreshOrder.
     */
    @Transactional
    public void generateDailyOrders() {
        LocalDate today = LocalDate.now();
        int todayBit = 1 << (today.getDayOfWeek().getValue() - 1); // Mon=1→bit0 … Sun=7→bit6

        List<FreshSubscription> active = new ArrayList<>(subscriptionRepository
                .findByStatus(FreshSubscription.Status.ACTIVE));
        active.sort(java.util.Comparator.comparing(FreshSubscription::getId)); // same lock order on every run

        // All subscriptions currently paused today.
        Set<Long> pausedIds = pauseRepository.findPausedSubscriptionIdsForDate(today)
                .stream().collect(Collectors.toSet());

        int generated = 0;
        for (FreshSubscription sub : active) {
            if (pausedIds.contains(sub.getId())) continue;
            if ((sub.getDeliveryDaysMask() & todayBit) == 0) continue;
            if (sub.getEndDate() != null && today.isAfter(sub.getEndDate())) continue;

            if (tryGenerateAndBillOrder(sub, today)) {
                generated++;
            }
        }
        log.info("Subscription scheduler: generated {} orders for {}", generated, today);
    }

    /** Generates daily orders for one specific community (callable on-demand or in tests). */
    @Transactional
    public int generateForCommunity(Long communityId, LocalDate date) {
        int dateBit = 1 << (date.getDayOfWeek().getValue() - 1);
        Set<Long> pausedIds = pauseRepository.findPausedSubscriptionIdsForDate(date)
                .stream().collect(Collectors.toSet());

        List<FreshSubscription> subs = new ArrayList<>(subscriptionRepository
                .findByCommunityIdAndStatus(communityId, FreshSubscription.Status.ACTIVE));
        subs.sort(java.util.Comparator.comparing(FreshSubscription::getId));

        int count = 0;
        for (FreshSubscription sub : subs) {
            if (pausedIds.contains(sub.getId())) continue;
            if ((sub.getDeliveryDaysMask() & dateBit) == 0) continue;
            if (sub.getEndDate() != null && date.isAfter(sub.getEndDate())) continue;

            if (tryGenerateAndBillOrder(sub, date)) {
                count++;
            }
        }
        return count;
    }

    private boolean tryGenerateAndBillOrder(FreshSubscription listed, LocalDate date) {
        // Hold the subscription row until this run commits: a concurrent run waits here, then finds
        // this run's order below and skips, so the wallet is charged once.
        FreshSubscription sub = subscriptionRepository.findByIdForUpdate(listed.getId()).orElse(null);
        if (sub == null || sub.getStatus() != FreshSubscription.Status.ACTIVE) {
            return false;
        }
        String marker = "Auto-generated from subscription #" + sub.getId() + " for " + date;
        List<FreshOrder> existing = orderRepository.findByResidentIdOrderByCreatedAtDesc(sub.getResidentId());
        if (existing != null && existing.stream().anyMatch(o -> o.getNotes() != null && o.getNotes().contains(marker))) {
            return false;
        }

        if (!hasAvailableStock(sub)) {
            log.warn("Subscription #{} skipped for {} due to insufficient stock.", sub.getId(), date);
            recordSkip(sub, date, "OUT_OF_STOCK", null);
            return false;
        }

        FreshOrder order = buildOrderFromSubscription(sub, date);
        if (manaPayGatewayService != null && order.getTotalAmount() != null
                && order.getTotalAmount().compareTo(BigDecimal.ZERO) > 0) {
            try {
                String manaRef = manaPayGatewayService.initiatePayment(
                        sub.getResidentId(),
                        sub.getCommunityId(),
                        order.getTotalAmount(),
                        "Mana Fresh Subscription #" + sub.getId() + " (" + date + ")");
                order.setNotes(order.getNotes() + " | WalletRef: " + manaRef);
            } catch (InsufficientWalletBalanceException ex) {
                log.warn("Subscription #{} skipped for {} — insufficient wallet balance for resident {}: {}",
                        sub.getId(), date, sub.getResidentId(), ex.getMessage());
                recordSkip(sub, date, "LOW_BALANCE", order.getTotalAmount());
                return false;
            }
        }

        orderRepository.save(order);
        if (sub.getLastSkippedOn() != null) {
            sub.setLastSkippedOn(null);
            sub.setLastSkipReason(null);
            subscriptionRepository.save(sub);
        }
        return true;
    }

    /** Keeps the skip on the subscription for the app, and tells the resident once per date. */
    private void recordSkip(FreshSubscription sub, LocalDate date, String reason, BigDecimal amount) {
        boolean alreadyTold = date.equals(sub.getLastSkippedOn()) && reason.equals(sub.getLastSkipReason());
        sub.setLastSkippedOn(date);
        sub.setLastSkipReason(reason);
        subscriptionRepository.save(sub);
        if (!alreadyTold && notificationService != null) {
            notificationService.notifyFreshSubscriptionSkipped(sub.getResidentId(), sub.getCommunityId(),
                    sub.getId(), date, reason, amount);
        }
    }

    private boolean hasAvailableStock(FreshSubscription sub) {
        if (vendorProductRepository == null || stockRepository == null || sub.getItems() == null) {
            return true;
        }
        for (FreshSubscriptionItem si : sub.getItems()) {
            VendorProduct vp = vendorProductRepository.findById(si.getVendorProductId()).orElse(null);
            if (vp == null || vp.getVariants() == null || vp.getVariants().isEmpty()) {
                continue;
            }
            List<FreshProductStock> allVariantStock = new ArrayList<>();
            for (VendorProductVariant variant : vp.getVariants()) {
                List<FreshProductStock> stocks = stockRepository.findBySkuId(variant.getSku());
                if (stocks != null) {
                    allVariantStock.addAll(stocks);
                }
            }
            if (!allVariantStock.isEmpty()) {
                BigDecimal available = allVariantStock.stream()
                        .map(FreshProductStock::getAvailableQty)
                        .reduce(BigDecimal.ZERO, BigDecimal::add);
                if (available.compareTo(si.getQuantity()) < 0) {
                    return false;
                }
            }
        }
        return true;
    }

    private FreshOrder buildOrderFromSubscription(FreshSubscription sub, LocalDate date) {
        FreshOrder order = FreshOrder.builder()
                .communityId(sub.getCommunityId())
                .residentId(sub.getResidentId())
                .status(FreshOrder.OrderStatus.CONFIRMED)
                .deliveryAddress(sub.getDeliveryAddress())
                .deliverySlot(sub.getDeliverySlot())
                .notes("Auto-generated from subscription #" + sub.getId() + " for " + date)
                .build();

        BigDecimal total = BigDecimal.ZERO;
        List<FreshOrderItem> items = new ArrayList<>();
        for (FreshSubscriptionItem si : sub.getItems()) {
            BigDecimal subtotal = si.getUnitPrice().multiply(si.getQuantity());
            FreshOrderItem item = FreshOrderItem.builder()
                    .order(order)
                    .productId(si.getVendorProductId())
                    .quantity(si.getQuantity().intValue())
                    .unitPrice(si.getUnitPrice())
                    .build();
            items.add(item);
            total = total.add(subtotal);
        }

        order.setItems(items);
        order.setTotalAmount(total);
        return order;
    }
}
