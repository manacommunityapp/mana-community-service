package com.manacommunity.api.fresh.subscription.service;

import com.manacommunity.api.fresh.entity.FreshOrder;
import com.manacommunity.api.fresh.entity.FreshOrderItem;
import com.manacommunity.api.fresh.repository.FreshOrderRepository;
import com.manacommunity.api.fresh.subscription.model.FreshSubscription;
import com.manacommunity.api.fresh.subscription.model.FreshSubscriptionItem;
import com.manacommunity.api.fresh.subscription.repository.FreshSubscriptionPauseRepository;
import com.manacommunity.api.fresh.subscription.repository.FreshSubscriptionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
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

    /**
     * Runs at 05:00 every morning.  For each active subscription whose
     * delivery-days bitmask includes today and that is not currently on
     * vacation pause, generates a confirmed FreshOrder.
     */
    @Scheduled(cron = "0 0 5 * * *")
    @Transactional
    public void generateDailyOrders() {
        LocalDate today = LocalDate.now();
        int todayBit = 1 << (today.getDayOfWeek().getValue() - 1); // Mon=1→bit0 … Sun=7→bit6

        List<FreshSubscription> active = subscriptionRepository
                .findByStatus(FreshSubscription.Status.ACTIVE);

        // All subscriptions currently paused today.
        Set<Long> pausedIds = pauseRepository.findPausedSubscriptionIdsForDate(today)
                .stream().collect(Collectors.toSet());

        int generated = 0;
        for (FreshSubscription sub : active) {
            if (pausedIds.contains(sub.getId())) continue;
            if ((sub.getDeliveryDaysMask() & todayBit) == 0) continue;
            if (sub.getEndDate() != null && today.isAfter(sub.getEndDate())) continue;

            FreshOrder order = buildOrderFromSubscription(sub, today);
            orderRepository.save(order);
            generated++;
        }
        log.info("Subscription scheduler: generated {} orders for {}", generated, today);
    }

    /** Generates daily orders for one specific community (callable on-demand or in tests). */
    @Transactional
    public int generateForCommunity(Long communityId, LocalDate date) {
        int dateBit = 1 << (date.getDayOfWeek().getValue() - 1);
        Set<Long> pausedIds = pauseRepository.findPausedSubscriptionIdsForDate(date)
                .stream().collect(Collectors.toSet());

        List<FreshSubscription> subs = subscriptionRepository
                .findByCommunityIdAndStatus(communityId, FreshSubscription.Status.ACTIVE);

        int count = 0;
        for (FreshSubscription sub : subs) {
            if (pausedIds.contains(sub.getId())) continue;
            if ((sub.getDeliveryDaysMask() & dateBit) == 0) continue;
            if (sub.getEndDate() != null && date.isAfter(sub.getEndDate())) continue;

            orderRepository.save(buildOrderFromSubscription(sub, date));
            count++;
        }
        return count;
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
