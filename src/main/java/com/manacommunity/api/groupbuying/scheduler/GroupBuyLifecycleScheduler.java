package com.manacommunity.api.groupbuying.scheduler;

import com.manacommunity.api.commerce.core.model.CommerceOrder;
import com.manacommunity.api.commerce.core.model.CommerceOrderStatus;
import com.manacommunity.api.commerce.core.repository.CommerceOrderRepository;
import com.manacommunity.api.groupbuying.model.*;
import com.manacommunity.api.groupbuying.repository.GroupBuyOrderRepository;
import com.manacommunity.api.groupbuying.repository.GroupDealRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class GroupBuyLifecycleScheduler {

    private final GroupDealRepository dealRepository;
    private final GroupBuyOrderRepository orderRepository;
    private final CommerceOrderRepository commerceOrderRepository;

    @Scheduled(fixedDelay = 60_000)
    @Transactional
    public void runLifecycleJobs() {
        releaseExpiredReservations();
        processEndedDeals();
    }

    private void releaseExpiredReservations() {
        LocalDateTime now = LocalDateTime.now();
        List<GroupBuyOrder> expiredOrders = orderRepository.findByStatusAndReservedUntilBefore(
                OrderStatus.PENDING_PAYMENT, now);

        if (expiredOrders.isEmpty()) return;

        log.info("GroupBuyLifecycleScheduler: Releasing {} expired order reservation(s)", expiredOrders.size());

        for (GroupBuyOrder ord : expiredOrders) {
            try {
                ord.setStatus(OrderStatus.CANCELLED);
                ord.setPaymentStatus("EXPIRED");
                ord.setRefundReason("Payment window expired (15m hold released)");
                orderRepository.save(ord);

                if (ord.getCommerceOrder() != null) {
                    CommerceOrder co = ord.getCommerceOrder();
                    co.setStatus(CommerceOrderStatus.CANCELLED);
                    co.setPaymentStatus("EXPIRED");
                    co.setCancellationReason("Payment window expired (15m hold released)");
                    commerceOrderRepository.save(co);
                }

                if (ord.getDeal() != null) {
                    dealRepository.findByIdForUpdate(ord.getDeal().getId()).ifPresent(deal -> {
                        int currentRes = deal.getReservedQty() != null ? deal.getReservedQty() : 0;
                        deal.setReservedQty(Math.max(0, currentRes - ord.getQuantity()));
                        dealRepository.save(deal);
                    });
                }
            } catch (Exception e) {
                log.error("Failed to release expired reservation for order {}: {}", ord.getOrderNumber(), e.getMessage());
            }
        }
    }

    private void processEndedDeals() {
        LocalDateTime now = LocalDateTime.now();
        List<GroupDeal> endedDeals = dealRepository.findByDealStatusInAndDealEndsAtBefore(
                List.of(DealStatus.OPEN), now);

        for (GroupDeal deal : endedDeals) {
            try {
                dealRepository.findByIdForUpdate(deal.getId()).ifPresent(lockedDeal -> {
                    if (lockedDeal.getDealStatus() != DealStatus.OPEN) return;

                    int committed = lockedDeal.getCommittedQty() != null ? lockedDeal.getCommittedQty() : 0;
                    int target = lockedDeal.getTargetQty() != null ? lockedDeal.getTargetQty() : 1;

                    if (committed >= target) {
                        lockedDeal.setDealStatus(DealStatus.TARGET_REACHED);
                        lockedDeal.setPriceLockedAt(now);
                        dealRepository.save(lockedDeal);
                        log.info("GroupBuyLifecycleScheduler: Deal '{}' TARGET_REACHED ({}/{}).",
                                lockedDeal.getTitle(), committed, target);
                    } else {
                        if (lockedDeal.getPricingModel() == PricingModel.THRESHOLD) {
                            lockedDeal.setDealStatus(DealStatus.TARGET_NOT_REACHED);
                            dealRepository.save(lockedDeal);
                            log.warn("GroupBuyLifecycleScheduler: Deal '{}' TARGET_NOT_REACHED ({}/{}).",
                                    lockedDeal.getTitle(), committed, target);

                            refundUnsuccessfulDealOrders(lockedDeal);
                        } else {
                            lockedDeal.setDealStatus(DealStatus.ORDER_PLACED);
                            dealRepository.save(lockedDeal);
                            log.info("GroupBuyLifecycleScheduler: Guaranteed deal '{}' marked ORDER_PLACED ({}/{}).",
                                    lockedDeal.getTitle(), committed, target);
                        }
                    }
                });
            } catch (Exception e) {
                log.error("Failed to process lifecycle for deal {}: {}", deal.getId(), e.getMessage());
            }
        }
    }

    private void refundUnsuccessfulDealOrders(GroupDeal deal) {
        List<GroupBuyOrder> orders = orderRepository.findByDealId(deal.getId());
        boolean refundRequired = false;

        for (GroupBuyOrder ord : orders) {
            if (ord.getStatus() == OrderStatus.CONFIRMED && "PAID".equals(ord.getPaymentStatus())) {
                refundRequired = true;
                log.error("Group-buy order {} requires a provider refund, but no verified refund integration is configured; paid and escrow state was preserved.", ord.getOrderNumber());
            } else if (ord.getStatus() == OrderStatus.PENDING_PAYMENT
                    && "INITIATED".equalsIgnoreCase(ord.getPaymentStatus())) {
                ord.setStatus(OrderStatus.CANCELLED);
                ord.setPaymentStatus("CANCELLED");
                ord.setRefundReason("Deal target not reached before payment");
                orderRepository.save(ord);
                if (ord.getCommerceOrder() != null) {
                    CommerceOrder commerceOrder = ord.getCommerceOrder();
                    commerceOrder.setStatus(CommerceOrderStatus.CANCELLED);
                    commerceOrder.setPaymentStatus("CANCELLED");
                    commerceOrder.setCancellationReason("Deal target not reached before payment");
                    commerceOrderRepository.save(commerceOrder);
                }
                if (ord.getDeal() != null) {
                    dealRepository.findByIdForUpdate(ord.getDeal().getId()).ifPresent(lockedDeal -> {
                        int reserved = lockedDeal.getReservedQty() != null ? lockedDeal.getReservedQty() : 0;
                        lockedDeal.setReservedQty(Math.max(0, reserved - ord.getQuantity()));
                        dealRepository.save(lockedDeal);
                    });
                }
            }
        }
        deal.setDealStatus(refundRequired ? DealStatus.REFUNDING : DealStatus.REFUNDED);
        dealRepository.save(deal);
    }
}
