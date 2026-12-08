package com.manacommunity.api.groupbuying.service;

import com.manacommunity.api.commerce.core.model.CommerceOrder;
import com.manacommunity.api.commerce.core.model.CommerceOrderStatus;
import com.manacommunity.api.commerce.core.model.CommercePayment;
import com.manacommunity.api.commerce.core.repository.CommerceOrderRepository;
import com.manacommunity.api.commerce.core.repository.CommercePaymentRepository;
import com.manacommunity.api.groupbuying.model.*;
import com.manacommunity.api.groupbuying.repository.GroupBuyOrderRepository;
import com.manacommunity.api.groupbuying.repository.GroupDealRepository;
import com.manacommunity.api.payments.entity.CashfreeOrder;
import com.manacommunity.api.payments.repository.CashfreeOrderRepository;
import com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand;
import com.manacommunity.api.cfbos.accounting.event.FinancialPostingEvent;
import com.manacommunity.api.cfbos.shared.enums.SourceModule;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class GroupBuyPaymentConfirmationService {

    private final GroupDealRepository dealRepository;
    private final GroupBuyOrderRepository orderRepository;
    private final CommerceOrderRepository commerceOrderRepository;
    private final CommercePaymentRepository commercePaymentRepository;
    private final CashfreeOrderRepository cashfreeOrderRepository;

    @Autowired(required = false)
    private ApplicationEventPublisher eventPublisher;
    @Transactional
    public void confirmPayment(Long commerceOrderId, String cfOrderId, String cfPaymentId, String paymentMethod, BigDecimal amount) {
        if (commerceOrderId == null || cfOrderId == null || cfOrderId.isBlank()
                || cfPaymentId == null || cfPaymentId.isBlank() || amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("Verified Cashfree order, payment, and positive amount are required.");
        }
        CashfreeOrder cashfreeOrder = cashfreeOrderRepository.findByManaOrderId(cfOrderId)
                .orElseThrow(() -> new IllegalArgumentException("Cashfree order does not exist."));
        if (!"PAID".equalsIgnoreCase(cashfreeOrder.getStatus())
                || !"GROUP_BUY_ORDER".equalsIgnoreCase(cashfreeOrder.getReferenceType())
                || !commerceOrderId.equals(cashfreeOrder.getReferenceId())
                || !cfPaymentId.equals(cashfreeOrder.getCfPaymentId())
                || cashfreeOrder.getAmount() == null || cashfreeOrder.getAmount().compareTo(amount) != 0) {
            throw new IllegalStateException("Cashfree payment record does not match the group-buy order.");
        }
        GroupBuyOrder order = orderRepository.findByCommerceOrderId(commerceOrderId)
                .orElseThrow(() -> new IllegalArgumentException("Group-buy order not found for commerceOrderId=" + commerceOrderId));

        if (order.getStatus() == OrderStatus.CONFIRMED && "PAID".equals(order.getPaymentStatus())) {
            if (cfPaymentId.equals(order.getTransactionId())) return;
            throw new IllegalStateException("Group-buy order is already paid by another transaction.");
        }

        if (order.getStatus() != OrderStatus.PENDING_PAYMENT || !"INITIATED".equalsIgnoreCase(order.getPaymentStatus())) {
            throw new IllegalStateException("Group-buy order is not awaiting payment.");
        }
        if (order.getTotalAmount() == null || order.getTotalAmount().compareTo(amount) != 0) {
            throw new IllegalArgumentException("Cashfree payment amount does not match the group-buy order total.");
        }
        CommerceOrder commerceOrder = order.getCommerceOrder();
        if (commerceOrder == null || !commerceOrderId.equals(commerceOrder.getId())
                || commerceOrder.getTotalAmount() == null || commerceOrder.getTotalAmount().compareTo(amount) != 0
                || commerceOrder.getBuyer() == null || order.getUser() == null
                || !commerceOrder.getBuyer().getId().equals(order.getUser().getId())) {
            throw new IllegalStateException("Commerce order does not match the group-buy payment.");
        }
        if (cashfreeOrder.getUser() == null || cashfreeOrder.getCommunity() == null
                || !cashfreeOrder.getUser().getId().equals(order.getUser().getId())
                || order.getCommunity() == null
                || !cashfreeOrder.getCommunity().getId().equals(order.getCommunity().getId())) {
            throw new IllegalStateException("Cashfree payer or community does not match the group-buy order.");
        }

        Long dealId = order.getDeal() != null ? order.getDeal().getId() : null;
        if (dealId == null) {
            throw new IllegalStateException("Group-buy order has no associated deal.");
        }

        GroupDeal deal = dealRepository.findByIdForUpdate(dealId)
                .orElseThrow(() -> new IllegalArgumentException("Deal not found: " + dealId));

        int qty = order.getQuantity();
        if (qty < 1 || deal.getReservedQty() == null || deal.getReservedQty() < qty) {
            throw new IllegalStateException("Group-buy inventory reservation is no longer valid.");
        }
        if (deal.getInventoryRemaining() != null && deal.getInventoryRemaining() < qty) {
            throw new IllegalStateException("Group-buy inventory is no longer available.");
        }

        // 1. Update deal reservations and committed quantities
        deal.setReservedQty(deal.getReservedQty() - qty);
        deal.setCommittedQty((deal.getCommittedQty() != null ? deal.getCommittedQty() : 0) + qty);
        deal.setCurrentParticipants((deal.getCurrentParticipants() != null ? deal.getCurrentParticipants() : 0) + 1);
        if (deal.getInventoryRemaining() != null) {
            deal.setInventoryRemaining(Math.max(0, deal.getInventoryRemaining() - qty));
        }

        BigDecimal prevTierPrice = deal.getCurrentTierPrice() != null ? deal.getCurrentTierPrice() : deal.getCurrentPrice();
        BigDecimal newTierPrice = prevTierPrice;

        if (deal.getPriceTiers() != null && !deal.getPriceTiers().isEmpty()) {
            for (GroupDealTier tier : deal.getPriceTiers()) {
                if (deal.getCommittedQty() >= tier.getMinQty()) {
                    newTierPrice = tier.getPrice();
                    deal.setCurrentTierPrice(tier.getPrice());
                }
            }
        }

        // Check target unlock
        if (deal.getTargetQty() != null && deal.getCommittedQty() >= deal.getTargetQty() && deal.getDealStatus() == DealStatus.OPEN) {
            deal.setDealStatus(DealStatus.TARGET_REACHED);
            deal.setPriceLockedAt(LocalDateTime.now());
            log.info("★ Target unlocked for group deal '{}' (Committed: {}/{})", deal.getTitle(), deal.getCommittedQty(), deal.getTargetQty());
        }

        dealRepository.save(deal);

        // 2. Update GroupBuyOrder
        order.setStatus(OrderStatus.CONFIRMED);
        order.setPaymentStatus("PAID");
        order.setPaymentMethod(paymentMethod != null ? paymentMethod : "CASHFREE");
        order.setTransactionId(cfPaymentId);
        order.setPaymentTimestamp(LocalDateTime.now());
        order.setReservedUntil(null);
        order.setEscrowHoldAmount(order.getTotalAmount());
        orderRepository.save(order);

        // 3. Update CommerceOrder
        commerceOrder.setStatus(CommerceOrderStatus.CONFIRMED);
        commerceOrder.setPaymentStatus("PAID");
        commerceOrder.setPaymentMethod(paymentMethod != null ? paymentMethod : "CASHFREE");
        commerceOrder.setHandoverOtp(order.getDeliveryOtp());
        commerceOrder.setQrToken(order.getQrToken());
        commerceOrderRepository.save(commerceOrder);

        var existingPayment = commercePaymentRepository.findByOrderId(commerceOrder.getId());
        if (existingPayment.isPresent()) {
            CommercePayment payment = existingPayment.get();
            if (!cfPaymentId.equals(payment.getPaymentRef()) || payment.getAmount().compareTo(amount) != 0
                    || !"CAPTURED".equalsIgnoreCase(payment.getStatus())) {
                throw new IllegalStateException("A different payment is already recorded for this commerce order.");
            }
        } else {
            CommercePayment payment = CommercePayment.builder()
                    .order(commerceOrder)
                    .paymentRef(cfPaymentId)
                    .gateway("CASHFREE")
                    .paymentMethod(paymentMethod != null ? paymentMethod : "CASHFREE")
                    .amount(amount)
                    .status("CAPTURED")
                    .capturedAt(LocalDateTime.now())
                    .build();
            commercePaymentRepository.save(payment);
        }

        // 4. Trigger retroactive tier refunds if unlocked
        if (newTierPrice.compareTo(prevTierPrice) < 0) {
            processTierPriceDropRefunds(deal, prevTierPrice, newTierPrice);
        }

        if (eventPublisher != null && order.getCommunity() != null
                && order.getTotalAmount() != null && order.getTotalAmount().compareTo(BigDecimal.ZERO) > 0) {
            eventPublisher.publishEvent(new FinancialPostingEvent(FinancialPostingCommand.builder()
                    .communityId(order.getCommunity().getId())
                    .sourceModule(SourceModule.MARKETPLACE)
                    .sourceDocumentType("GROUP_BUY_ORDER")
                    .sourceDocumentId(order.getId())
                    .postingType(FinancialPostingCommand.PostingType.PAYMENT_CAPTURED)
                    .baseAmount(order.getTotalAmount())
                    .entryDate(LocalDate.now())
                    .narration("Group buy payment confirmed for order " + order.getOrderNumber())
                    .build()));
        }

        log.info("✓ Payment confirmed for Group Order {} (Deal: '{}', Qty: {}, Amount: ₹{})",
                order.getOrderNumber(), deal.getTitle(), qty, order.getTotalAmount());
    }

    private void processTierPriceDropRefunds(GroupDeal deal, BigDecimal oldPrice, BigDecimal newTierPrice) {
        List<GroupBuyOrder> priorOrders = orderRepository.findByDealId(deal.getId());
        BigDecimal priceDiff = oldPrice.subtract(newTierPrice);
        if (priceDiff.compareTo(BigDecimal.ZERO) <= 0) return;

        int pendingOrdersRepriced = 0;
        int paidOrdersAwaitingProviderRefund = 0;

        for (GroupBuyOrder ord : priorOrders) {
            if (ord.getStatus() == OrderStatus.PENDING_PAYMENT
                    && "INITIATED".equalsIgnoreCase(ord.getPaymentStatus())) {
                BigDecimal orderRefund = priceDiff.multiply(BigDecimal.valueOf(ord.getQuantity()));
                BigDecimal currentSavings = ord.getSavingsAmount() != null ? ord.getSavingsAmount() : BigDecimal.ZERO;
                ord.setSavingsAmount(currentSavings.add(orderRefund));
                ord.setUnitPrice(newTierPrice);
                ord.setTotalAmount(newTierPrice.multiply(BigDecimal.valueOf(ord.getQuantity())));
                orderRepository.save(ord);
                if (ord.getCommerceOrder() != null) {
                    CommerceOrder co = ord.getCommerceOrder();
                    co.setTotalAmount(ord.getTotalAmount());
                    co.setSavingsAmount(ord.getSavingsAmount());
                    commerceOrderRepository.save(co);
                }
                pendingOrdersRepriced++;
            } else if ("PAID".equalsIgnoreCase(ord.getPaymentStatus())) {
                paidOrdersAwaitingProviderRefund++;
            }
        }
        if (paidOrdersAwaitingProviderRefund > 0) {
            log.warn("Tier price dropped for deal '{}' but {} paid orders require a configured payment-provider refund; their charged totals were preserved.",
                    deal.getTitle(), paidOrdersAwaitingProviderRefund);
        }
        log.info("Tier unlocked for deal '{}' (New Price: ₹{}); repriced {} unpaid reserved orders.",
                deal.getTitle(), newTierPrice, pendingOrdersRepriced);
    }
}
