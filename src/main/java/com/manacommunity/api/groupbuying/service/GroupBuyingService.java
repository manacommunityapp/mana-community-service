package com.manacommunity.api.groupbuying.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.commerce.core.model.CommerceChannel;
import com.manacommunity.api.commerce.core.model.CommerceOrder;
import com.manacommunity.api.commerce.core.model.CommerceOrderItem;
import com.manacommunity.api.commerce.core.model.CommerceOrderStatus;
import com.manacommunity.api.commerce.core.repository.CommerceOrderItemRepository;
import com.manacommunity.api.commerce.core.repository.CommerceOrderRepository;
import com.manacommunity.api.groupbuying.dto.*;
import com.manacommunity.api.groupbuying.model.*;
import com.manacommunity.api.groupbuying.repository.*;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class GroupBuyingService {

    @PersistenceContext
    private EntityManager entityManager;
    private static final java.security.SecureRandom PIN_RANDOM = new java.security.SecureRandom();


    private final GroupDealRepository dealRepository;
    private final GroupBuyOrderRepository orderRepository;
    private final CommunityDemandRepository demandRepository;
    private final OrderReviewRepository reviewRepository;
    private final OrderDisputeRepository disputeRepository;
    private final BuyingGroupRepository buyingGroupRepository;
    private final BuyingGroupMemberRepository buyingGroupMemberRepository;
    private final MonthlyCommunityBasketRepository monthlyBasketRepository;
    private final MonthlyBasketSubscriptionRepository monthlyBasketSubscriptionRepository;
    private final GroupDealSettlementRepository settlementRepository;
    private final CommerceOrderRepository commerceOrderRepository;
    private final CommerceOrderItemRepository commerceOrderItemRepository;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final SecureRandom secureRandom = new SecureRandom();

    public List<GroupDealResponse> getDeals(Long communityId) {
        List<GroupDeal> deals = dealRepository.findByCommunityIdOrderByCreatedAtDesc(communityId);
        return deals.stream().map(this::mapToDealResponse).collect(Collectors.toList());
    }

    public GroupDealResponse getDealById(Long dealId, Long communityId) {
        GroupDeal deal = dealRepository.findById(dealId)
                .orElseThrow(() -> new IllegalArgumentException("Deal not found: " + dealId));
        if (deal.getCommunity() == null || !Objects.equals(deal.getCommunity().getId(), communityId)) {
            throw new org.springframework.security.access.AccessDeniedException("Deal is outside the current community.");
        }
        return mapToDealResponse(deal);
    }

    public List<GroupDealResponse> getAlmostUnlocked(Long communityId) {
        return dealRepository.findByCommunityIdAndIsAlmostUnlockedTrue(communityId)
                .stream().map(this::mapToDealResponse).collect(Collectors.toList());
    }

    public List<GroupDealResponse> getFeaturedDeals(Long communityId) {
        return dealRepository.findByCommunityIdAndIsTrendingTrue(communityId)
                .stream().map(this::mapToDealResponse).collect(Collectors.toList());
    }

    public List<GroupDealResponse> getFestivalDeals(Long communityId) {
        return dealRepository.findByCommunityIdAndIsFestivalDealTrue(communityId)
                .stream().map(this::mapToDealResponse).collect(Collectors.toList());
    }

    // ── Fraud Control & Order Velocity Checks ─────────────────────────────
    private void enforceOrderFraudControls(GroupDeal deal, AppUser user, int requestedQty) {
        int maxAllowedPerHousehold = 20;
        List<GroupBuyOrder> existingUserOrders = orderRepository.findByUserIdOrderByCreatedAtDesc(user.getId())
                .stream()
                .filter(o -> o.getDeal() != null && o.getDeal().getId().equals(deal.getId()))
                .filter(o -> o.getStatus() != OrderStatus.CANCELLED)
                .collect(Collectors.toList());
        
        int alreadyOrdered = existingUserOrders.stream().mapToInt(GroupBuyOrder::getQuantity).sum();
        if (alreadyOrdered + requestedQty > maxAllowedPerHousehold) {
            throw new IllegalArgumentException("Order limit exceeded. Maximum " + maxAllowedPerHousehold + 
                    " units per household allowed for this deal. You already committed " + alreadyOrdered + " units.");
        }

        if (deal.getDealStatus() != DealStatus.OPEN) {
            throw new IllegalStateException("Deal is no longer open for participation (Current status: " + deal.getDealStatus() + ")");
        }
        if (deal.getDealEndsAt() != null && LocalDateTime.now().isAfter(deal.getDealEndsAt())) {
            throw new IllegalStateException("Deal has expired on " + deal.getDealEndsAt());
        }

        int committed = deal.getCommittedQty() != null ? deal.getCommittedQty() : 0;
        int reserved = deal.getReservedQty() != null ? deal.getReservedQty() : 0;
        if (deal.getInventoryRemaining() != null && (committed + reserved + requestedQty) > deal.getInventoryRemaining()) {
            throw new IllegalStateException("Insufficient inventory remaining for this deal. Available: " + 
                    Math.max(0, deal.getInventoryRemaining() - (committed + reserved)));
        }
    }

    @Transactional
    public GroupOrderResponse joinDeal(Long dealId, AppUser user, JoinDealRequest request) {
        GroupDeal deal = dealRepository.findByIdForUpdate(dealId)
                .orElseGet(() -> dealRepository.findById(dealId)
                        .orElseThrow(() -> new IllegalArgumentException("Deal not found: " + dealId)));

        if (deal.getCommunity() == null || user == null || user.getCommunity() == null
                || !Objects.equals(deal.getCommunity().getId(), user.getCommunity().getId())) {
            throw new org.springframework.security.access.AccessDeniedException("Deal is outside the current community.");
        }
        if (!Boolean.TRUE.equals(deal.getVendorVerified())) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,
                    "This deal cannot accept orders until the vendor has been verified.");
        }

        if (request.getQuantity() == null || request.getQuantity() < 1) {
            throw new IllegalArgumentException("Order quantity must be at least one.");
        }
        int qty = request.getQuantity();
        enforceOrderFraudControls(deal, user, qty);

        BigDecimal unitPrice = deal.getCurrentTierPrice() != null ? deal.getCurrentTierPrice() : deal.getCurrentPrice();
        BigDecimal total = unitPrice.multiply(BigDecimal.valueOf(qty));
        BigDecimal savings = deal.getMrp() != null ? deal.getMrp().subtract(unitPrice).multiply(BigDecimal.valueOf(qty)) : BigDecimal.ZERO;

        String orderNum;
        int attempts = 0;
        do {
            orderNum = "GB-" + LocalDateTime.now().getYear() + "-" + String.format("%05d", secureRandom.nextInt(100000));
            attempts++;
        } while (orderRepository.findByOrderNumber(orderNum).isPresent() && attempts < 5);

        String qrToken = "TKN-" + dealId + "-" + System.currentTimeMillis() + "-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        String deliveryOtp = String.format("%06d", secureRandom.nextInt(900000) + 100000);

        // Atomically reserve quantity on the deal
        deal.setReservedQty((deal.getReservedQty() != null ? deal.getReservedQty() : 0) + qty);
        dealRepository.save(deal);

        // Authoritative CommerceOrder
        CommerceOrder commerceOrder = CommerceOrder.builder()
                .orderNumber(orderNum)
                .channel(CommerceChannel.GROUP_BUY)
                .buyer(user)
                .seller(null)
                .vendorId(deal.getVendorId() != null ? deal.getVendorId() : "VND-LOCAL")
                .vendorName(deal.getVendor() != null ? deal.getVendor() : "Community Vendor")
                .community(deal.getCommunity() != null ? deal.getCommunity() : user.getCommunity())
                .channelReferenceId(String.valueOf(deal.getId()))
                .status(CommerceOrderStatus.PENDING)
                .subtotalAmount(total)
                .totalAmount(total)
                .savingsAmount(savings)
                .paymentMethod(request.getPaymentMethod() != null ? request.getPaymentMethod() : (request.getPaymentType() != null ? request.getPaymentType() : "CASHFREE"))
                .paymentStatus("INITIATED")
                .fulfillmentType(deal.getPickupPoint() != null ? "CLUBHOUSE_PICKUP" : "HOME_DELIVERY")
                .deliveryAddress(request.getDeliveryAddress() != null ? request.getDeliveryAddress() : (user.getFlatNo() != null ? "Flat " + user.getFlatNo() : "Clubhouse"))
                .pickupPoint(deal.getPickupPoint())
                .handoverOtp(deliveryOtp)
                .qrToken(qrToken)
                .isEscrowLocked(true)
                .notes(request.getSpecialNotes())
                .build();
        commerceOrder = commerceOrderRepository.save(commerceOrder);

        CommerceOrderItem item = CommerceOrderItem.builder()
                .order(commerceOrder)
                .productId(String.valueOf(deal.getId()))
                .title(deal.getTitle())
                .unitPrice(unitPrice)
                .quantity(qty)
                .totalPrice(total)
                .imageUrl(deal.getImageUrl())
                .build();
        commerceOrderItemRepository.save(item);

        GroupBuyOrder order = GroupBuyOrder.builder()
                .orderNumber(orderNum)
                .community(deal.getCommunity() != null ? deal.getCommunity() : user.getCommunity())
                .user(user)
                .deal(deal)
                .dealTitle(deal.getTitle())
                .quantity(qty)
                .unitPrice(unitPrice)
                .totalAmount(total)
                .savingsAmount(savings)
                .status(OrderStatus.PENDING_PAYMENT)
                .paymentStatus("INITIATED")
                .paymentMethod(commerceOrder.getPaymentMethod())
                .escrowHoldAmount(total)
                .qrToken(qrToken)
                .deliveryOtp(deliveryOtp)
                .pickupPoint(deal.getPickupPoint())
                .pickupDate(deal.getPickupDate())
                .deliveryAddress(commerceOrder.getDeliveryAddress())
                .specialNotes(request.getSpecialNotes())
                .commerceOrder(commerceOrder)
                .reservedUntil(LocalDateTime.now().plusMinutes(15))
                .build();

        orderRepository.save(order);
        return mapToOrderResponse(order);
    }

    @Transactional
    public GroupOrderResponse checkoutGroupBuy(Long dealId, AppUser user, GroupBuyCheckoutRequest request) {
        JoinDealRequest joinReq = new JoinDealRequest();
        joinReq.setQuantity(request.getQuantity());
        joinReq.setPaymentMethod(request.getPaymentMethod());
        joinReq.setDeliveryAddress(request.getDeliveryAddress() != null ? request.getDeliveryAddress() : request.getDeliveryAddressOrPickup());
        joinReq.setSpecialNotes(request.getSpecialNotes() != null ? request.getSpecialNotes() : request.getDeliveryNotes());
        return joinDeal(dealId, user, joinReq);
    }

    // ── Full Payment Processing & Escrow Hold ──────────────────────────────
    @Transactional
    public OrderPaymentResponse processOrderPayment(String orderNumber, AppUser user, OrderPaymentRequest request) {
        GroupBuyOrder order = orderRepository.findByOrderNumber(orderNumber)
                .orElseThrow(() -> new IllegalArgumentException("Order not found: " + orderNumber));
        if (order.getUser() == null || !order.getUser().getId().equals(user.getId())) {
            throw new org.springframework.security.access.AccessDeniedException("Order belongs to another user.");
        }
        throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,
                "Group-buy payment confirmation is accepted only after verified Cashfree webhook processing.");
    }

    // ── Retroactive Tier Price Drop Refund Engine ───────────────────────────
    @Transactional
    public void processTierPriceDropRefunds(GroupDeal deal, BigDecimal oldPrice, BigDecimal newTierPrice) {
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
                    CommerceOrder commerceOrder = ord.getCommerceOrder();
                    commerceOrder.setTotalAmount(ord.getTotalAmount());
                    commerceOrder.setSavingsAmount(ord.getSavingsAmount());
                    commerceOrderRepository.save(commerceOrder);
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

    // ── Order Cancellation & Refund ────────────────────────────────────────
    @Transactional
    public GroupOrderResponse cancelOrder(String orderNumber, AppUser user, OrderCancellationRequest request) {
        GroupBuyOrder order = orderRepository.findByOrderNumber(orderNumber)
                .orElseThrow(() -> new IllegalArgumentException("Order not found: " + orderNumber));

        if (order.getUser() == null || !order.getUser().getId().equals(user.getId())) {
            throw new org.springframework.security.access.AccessDeniedException("Only the order owner can cancel this order.");
        }

        if (order.getStatus() == OrderStatus.OUT_FOR_DELIVERY || order.getStatus() == OrderStatus.DELIVERED || order.getStatus() == OrderStatus.PICKED_UP) {
            throw new IllegalStateException("Order is already " + order.getStatus() + " and cannot be cancelled. Please raise a dispute.");
        }

        boolean wasPending = order.getStatus() == OrderStatus.PENDING_PAYMENT
                && "INITIATED".equalsIgnoreCase(order.getPaymentStatus());
        if (!wasPending) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,
                    "Paid group-buy cancellations are unavailable until Cashfree refunds are configured.");
        }

        order.setStatus(OrderStatus.CANCELLED);
        order.setPaymentStatus("CANCELLED");
        order.setEscrowHoldAmount(BigDecimal.ZERO);
        orderRepository.save(order);

        if (order.getCommerceOrder() != null) {
            CommerceOrder co = order.getCommerceOrder();
            co.setStatus(CommerceOrderStatus.CANCELLED);
            co.setPaymentStatus("CANCELLED");
            commerceOrderRepository.save(co);
        }

        GroupDeal deal = order.getDeal();
        if (deal != null) {
            int newReserved = Math.max(0, (deal.getReservedQty() != null ? deal.getReservedQty() : 0) - order.getQuantity());
            deal.setReservedQty(newReserved);
            dealRepository.save(deal);
        }

        log.info("Pending-payment group-buy order {} cancelled and its reservation released.", orderNumber);
        return mapToOrderResponse(order);
    }

    public List<GroupDealResponse> getVendorDeals(String vendorId, Long communityId) {
        if (vendorId == null || vendorId.isBlank()) {
            throw new org.springframework.security.access.AccessDeniedException("A vendor account is required.");
        }
        List<GroupDeal> deals = dealRepository.findByVendorIdOrderByCreatedAtDesc(vendorId).stream()
                .filter(deal -> deal.getCommunity() != null && Objects.equals(deal.getCommunity().getId(), communityId))
                .collect(Collectors.toList());
        return deals.stream().map(this::mapToDealResponse).collect(Collectors.toList());
    }

    // ── Vendor Fulfillment & Doorstep Delivery ─────────────────────────────
    public List<GroupOrderResponse> getVendorOrders(String vendorId, Long communityId) {
        if (vendorId == null || vendorId.isBlank()) {
            throw new org.springframework.security.access.AccessDeniedException("A vendor account is required.");
        }
        List<GroupDeal> vendorDeals = dealRepository.findByVendorIdOrderByCreatedAtDesc(vendorId).stream()
                .filter(deal -> deal.getCommunity() != null && Objects.equals(deal.getCommunity().getId(), communityId))
                .collect(Collectors.toList());
        List<Long> dealIds = vendorDeals.stream().map(GroupDeal::getId).collect(Collectors.toList());
        
        List<GroupBuyOrder> allOrders = new ArrayList<>();
        for (Long dId : dealIds) {
            allOrders.addAll(orderRepository.findByDealId(dId));
        }
        return allOrders.stream().map(this::mapToOrderResponse).collect(Collectors.toList());
    }

    @Transactional
    public GroupOrderResponse updateFulfillment(String orderNumber, AppUser vendorUser, OrderFulfillmentUpdateRequest request) {
        GroupBuyOrder order = orderRepository.findByOrderNumber(orderNumber)
                .orElseThrow(() -> new IllegalArgumentException("Order not found: " + orderNumber));

        requireOrderVendor(order, vendorUser);
        if (!"PAID".equalsIgnoreCase(order.getPaymentStatus())) {
            throw new IllegalStateException("Only paid orders can be fulfilled.");
        }

        try {
            OrderStatus newStatus = OrderStatus.valueOf(request.getStatus().toUpperCase());
            if (!EnumSet.of(OrderStatus.PREPARING, OrderStatus.OUT_FOR_DELIVERY,
                    OrderStatus.READY_FOR_PICKUP).contains(newStatus)) {
                throw new IllegalArgumentException("Status is not a valid vendor fulfillment transition: " + newStatus);
            }
            boolean allowedTransition = switch (order.getStatus()) {
                case CONFIRMED -> newStatus == OrderStatus.PREPARING || newStatus == OrderStatus.READY_FOR_PICKUP;
                case PREPARING -> newStatus == OrderStatus.OUT_FOR_DELIVERY || newStatus == OrderStatus.READY_FOR_PICKUP;
                case OUT_FOR_DELIVERY -> newStatus == OrderStatus.OUT_FOR_DELIVERY;
                case READY_FOR_PICKUP -> newStatus == OrderStatus.READY_FOR_PICKUP;
                default -> false;
            };
            if (!allowedTransition) throw new IllegalStateException("Invalid fulfillment transition from " + order.getStatus() + " to " + newStatus);
            if (order.getStatus() == OrderStatus.CANCELLED || order.getStatus() == OrderStatus.REFUNDED
                    || order.getStatus() == OrderStatus.DELIVERED || order.getStatus() == OrderStatus.PICKED_UP) {
                throw new IllegalStateException("Order can no longer be updated from " + order.getStatus());
            }
            order.setStatus(newStatus);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid status: " + request.getStatus());
        }

        if (request.getTrackingNumber() != null) order.setTrackingNumber(request.getTrackingNumber());
        if (request.getDeliveryPartnerName() != null) order.setDeliveryPartnerName(request.getDeliveryPartnerName());
        if (request.getDeliveryPartnerPhone() != null) order.setDeliveryPartnerPhone(request.getDeliveryPartnerPhone());
        if (request.getNotes() != null) order.setSpecialNotes(request.getNotes());

        orderRepository.save(order);
        return mapToOrderResponse(order);
    }

    @Transactional
    public GroupOrderResponse verifyDeliveryOtp(AppUser vendorUser, DeliveryVerificationRequest request) {
        GroupBuyOrder order = orderRepository.findByOrderNumber(request.getOrderNumber())
                .orElseThrow(() -> new IllegalArgumentException("Order not found: " + request.getOrderNumber()));

        requireOrderVendor(order, vendorUser);
        if (!"PAID".equalsIgnoreCase(order.getPaymentStatus())
                || (order.getStatus() != OrderStatus.OUT_FOR_DELIVERY && order.getStatus() != OrderStatus.PREPARING)) {
            throw new IllegalStateException("Only paid orders in fulfillment can be marked delivered.");
        }

        if (order.getDeliveryOtp() == null || !order.getDeliveryOtp().trim().equals(request.getDeliveryOtp().trim())) {
            throw new IllegalArgumentException("Invalid Delivery OTP. Please verify with resident.");
        }

        order.setStatus(OrderStatus.DELIVERED);
        order.setDeliveryTimestamp(LocalDateTime.now());
        orderRepository.save(order);

        log.info("✓ Doorstep delivery verified via OTP for order {}", request.getOrderNumber());
        return mapToOrderResponse(order);
    }

    // ── Vendor Settlement Engine ───────────────────────────────────────────
    public List<VendorSettlementResponse> getVendorSettlements(Long communityId, String vendorId) {
        if (vendorId == null || vendorId.isBlank()) {
            throw new org.springframework.security.access.AccessDeniedException("A vendor account is required.");
        }
        List<GroupDealSettlement> settlements = settlementRepository.findByVendorIdOrderByCreatedAtDesc(vendorId).stream()
                .filter(settlement -> settlement.getCommunity() != null
                        && Objects.equals(settlement.getCommunity().getId(), communityId))
                .collect(Collectors.toList());
        return settlements.stream().map(this::mapToSettlementResponse).collect(Collectors.toList());
    }

    @Transactional
    public VendorSettlementResponse generateDealSettlement(Long dealId, AppUser vendorUser) {
        GroupDeal deal = dealRepository.findById(dealId)
                .orElseThrow(() -> new IllegalArgumentException("Deal not found: " + dealId));
        if (!isVendor(deal, vendorUser)) {
            throw new org.springframework.security.access.AccessDeniedException("Only the deal's vendor can request its settlement.");
        }

        List<GroupBuyOrder> orders = orderRepository.findByDealId(dealId)
                .stream()
                .filter(o -> "PAID".equalsIgnoreCase(o.getPaymentStatus()))
                .collect(Collectors.toList());
        if (orders.isEmpty()) throw new IllegalStateException("A settlement requires paid orders.");

        int totalOrders = orders.size();
        int totalQuantity = orders.stream().mapToInt(GroupBuyOrder::getQuantity).sum();
        BigDecimal grossSales = orders.stream()
                .map(GroupBuyOrder::getTotalAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal tierRefunds = orders.stream()
                .map(o -> o.getTierPriceRefundAmount() != null ? o.getTierPriceRefundAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal commRate = new BigDecimal("3.00");
        BigDecimal platformComm = grossSales.multiply(commRate).divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);

        BigDecimal reserveRate = new BigDecimal("1.00");
        BigDecimal communityReserve = grossSales.multiply(reserveRate).divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);

        BigDecimal netPayout = grossSales.subtract(platformComm).subtract(communityReserve);

        GroupDealSettlement settlement = settlementRepository.findByDealId(dealId)
                .orElse(GroupDealSettlement.builder()
                        .deal(deal)
                        .dealTitle(deal.getTitle())
                        .community(deal.getCommunity())
                        .vendorId(deal.getVendorId() != null ? deal.getVendorId() : "VND-" + deal.getId())
                        .vendorName(deal.getVendor() != null ? deal.getVendor() : "Community Vendor")
                        .build());

        settlement.setTotalOrders(totalOrders);
        settlement.setTotalQuantity(totalQuantity);
        settlement.setGrossSalesAmount(grossSales);
        settlement.setPlatformCommissionRate(commRate);
        settlement.setPlatformCommissionAmount(platformComm);
        settlement.setCommunityReserveRate(reserveRate);
        settlement.setCommunityReserveAmount(communityReserve);
        settlement.setTierRefundsTotal(tierRefunds);
        settlement.setNetVendorPayout(netPayout);
        if ("SETTLED".equalsIgnoreCase(settlement.getSettlementStatus())) {
            throw new IllegalStateException("A settled deal cannot be recalculated.");
        }
        settlement.setSettlementStatus("PENDING");

        settlementRepository.save(settlement);

        for (GroupBuyOrder ord : orders) {
            ord.setSettlementId(settlement.getId());
            orderRepository.save(ord);
        }

        return mapToSettlementResponse(settlement);
    }

    @Transactional
    public VendorSettlementResponse payoutSettlement(Long settlementId, AppUser vendorUser, String payoutReference) {
        GroupDealSettlement settlement = settlementRepository.findById(settlementId)
                .orElseThrow(() -> new IllegalArgumentException("Settlement not found: " + settlementId));
        if (settlement.getDeal() == null || !isVendor(settlement.getDeal(), vendorUser)) {
            throw new org.springframework.security.access.AccessDeniedException("Only the settlement vendor can request a payout.");
        }
        throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,
                "Group-buy settlement payouts are unavailable until a verified payout provider is configured.");
    }

    // ── Order Reviews, Disputes, and Pickup verification ───────────────────
    @Transactional
    public AuthorizedCollectorResponse authorizeCollector(String orderNumber, AppUser user, AuthorizeCollectorRequest request) {
        GroupBuyOrder order = orderRepository.findByOrderNumber(orderNumber)
                .orElseThrow(() -> new IllegalArgumentException("Order not found: " + orderNumber));
        requireOrderOwner(order, user);
        if (order.getStatus() == OrderStatus.CANCELLED || order.getStatus() == OrderStatus.REFUNDED
                || order.getStatus() == OrderStatus.PICKED_UP || order.getStatus() == OrderStatus.DELIVERED) {
            throw new IllegalStateException("A collector cannot be authorized for an inactive or completed order.");
        }

        String name = request.getName() == null ? "" : request.getName().trim();
        if (name.isEmpty()) throw new IllegalArgumentException("Enter the name of the person collecting.");
        String relation = request.getRelation() != null && !request.getRelation().isBlank()
                ? request.getRelation().trim() : request.getRelationship();
        String pin = String.format("%04d", PIN_RANDOM.nextInt(9000) + 1000);
        order.setCollectorName(name);
        order.setCollectorRelation(relation);
        order.setCollectorPin(pin);
        orderRepository.save(order);

        return AuthorizedCollectorResponse.builder()
                .orderNumber(orderNumber)
                .collectorName(name)
                .collectorRelation(relation)
                .collectorPin(pin)
                .authorizedAt(LocalDateTime.now())
                .build();
    }

    @Transactional
    public OrderReviewResponse submitReview(AppUser user, OrderReviewRequest request) {
        GroupBuyOrder order = orderRepository.findByOrderNumber(request.getOrderId())
                .orElseThrow(() -> new IllegalArgumentException("Order not found: " + request.getOrderId()));
        requireOrderOwner(order, user);
        if (order.getDeal() == null || !String.valueOf(order.getDeal().getId()).equals(request.getDealId())) {
            throw new IllegalArgumentException("Review deal does not match the order.");
        }
        if (order.getStatus() != OrderStatus.DELIVERED && order.getStatus() != OrderStatus.PICKED_UP) {
            throw new IllegalStateException("Only completed orders can be reviewed.");
        }
        if (!reviewRepository.findByOrderId(request.getOrderId()).isEmpty()) {
            throw new IllegalStateException("This order already has a review.");
        }
        OrderReview review = OrderReview.builder()
                .orderId(request.getOrderId())
                .dealId(request.getDealId())
                .user(user)
                .residentName(user.getFullName() != null ? user.getFullName() : (request.getResidentName() != null ? request.getResidentName() : "Resident"))
                .productRating(request.getProductRating() != null ? request.getProductRating() : 5)
                .deliveryRating(request.getDeliveryRating() != null ? request.getDeliveryRating() : 5)
                .comment(request.getComment())
                .build();

        reviewRepository.save(review);
        return mapToReviewResponse(review);
    }

    public List<OrderReviewResponse> getReviewsForDeal(String dealId, Long communityId) {
        GroupDeal deal;
        try {
            deal = dealRepository.findById(Long.valueOf(dealId))
                    .orElseThrow(() -> new IllegalArgumentException("Deal not found: " + dealId));
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Invalid deal ID: " + dealId);
        }
        if (deal.getCommunity() == null || !Objects.equals(deal.getCommunity().getId(), communityId)) {
            throw new org.springframework.security.access.AccessDeniedException("Deal is outside the current community.");
        }
        return reviewRepository.findByDealIdOrderByCreatedAtDesc(dealId)
                .stream().map(this::mapToReviewResponse).collect(Collectors.toList());
    }

    @Transactional
    public OrderDisputeResponse raiseDispute(AppUser user, OrderDisputeRequest request) {
        String dispNum = "DISP-" + System.currentTimeMillis() + "-" + (int)(Math.random() * 900 + 100);
        OrderDispute dispute = OrderDispute.builder()
                .disputeNumber(dispNum)
                .orderId(request.getOrderId())
                .dealId(request.getDealId())
                .dealTitle(request.getDealTitle())
                .user(user)
                .residentName(user.getFullName() != null ? user.getFullName() : "Resident")
                .flatNumber(user.getFlatNo() != null ? user.getFlatNo() : "N/A")
                .reason(request.getReason())
                .requestedResolution(request.getRequestedResolution() != null ? request.getRequestedResolution() : "REFUND")
                .claimAmount(request.getClaimAmount() != null ? request.getClaimAmount() : BigDecimal.ZERO)
                .description(request.getDescription())
                .status("SUBMITTED")
                .build();

        GroupBuyOrder order = orderRepository.findByOrderNumber(request.getOrderId())
                .orElseThrow(() -> new IllegalArgumentException("Order not found: " + request.getOrderId()));
        requireOrderOwner(order, user);
        if (order.getDeal() == null || !String.valueOf(order.getDeal().getId()).equals(request.getDealId())) {
            throw new IllegalArgumentException("Dispute deal does not match the order.");
        }
        if (request.getClaimAmount() != null && request.getClaimAmount().compareTo(order.getTotalAmount()) > 0) {
            throw new IllegalArgumentException("Dispute claim cannot exceed the order total.");
        }
        if (request.getRequestedResolution() != null
                && !Set.of("REFUND", "REPLACEMENT", "EXCHANGE", "REPAIR", "OTHER")
                .contains(request.getRequestedResolution().trim().toUpperCase(Locale.ROOT))) {
            throw new IllegalArgumentException("Unsupported dispute resolution request.");
        }

        disputeRepository.save(dispute);
        return mapToDisputeResponse(dispute);
    }

    public List<OrderDisputeResponse> getUserDisputes(Long userId) {
        return disputeRepository.findByUserIdOrderByCreatedAtDesc(userId)
                .stream().map(this::mapToDisputeResponse).collect(Collectors.toList());
    }

    @Transactional
    public PickupVerificationResponse verifyPickupPass(AppUser vendorUser, PickupVerificationRequest request) {
        GroupBuyOrder order = null;
        if (request.getQrToken() != null && !request.getQrToken().isEmpty()) {
            order = orderRepository.findByQrToken(request.getQrToken()).orElse(null);
        }
        if (order == null && request.getOrderNumber() != null) {
            order = orderRepository.findByOrderNumber(request.getOrderNumber()).orElse(null);
        }

        if (order == null) {
            return PickupVerificationResponse.builder()
                    .valid(false)
                    .message("Invalid pickup token or order number")
                    .build();
        }

        requireOrderVendor(order, vendorUser);
        if (!"PAID".equalsIgnoreCase(order.getPaymentStatus())
                || order.getStatus() != OrderStatus.READY_FOR_PICKUP) {
            return PickupVerificationResponse.builder().valid(false).orderNumber(order.getOrderNumber())
                    .message("Order is not paid and ready for pickup").build();
        }

        if (request.getQrToken() == null || order.getQrToken() == null
                || !java.security.MessageDigest.isEqual(
                        order.getQrToken().getBytes(java.nio.charset.StandardCharsets.UTF_8),
                        request.getQrToken().getBytes(java.nio.charset.StandardCharsets.UTF_8))) {
            return PickupVerificationResponse.builder().valid(false).orderNumber(order.getOrderNumber())
                    .message("A valid pickup QR token is required").build();
        }

        if (order.getStatus() == OrderStatus.PICKED_UP || order.getStatus() == OrderStatus.DELIVERED) {
            return PickupVerificationResponse.builder()
                    .valid(false)
                    .orderNumber(order.getOrderNumber())
                    .message("Order has already been picked up / delivered")
                    .build();
        }

        if (order.getCollectorPin() != null && !order.getCollectorPin().isBlank()) {
            if (request.getCollectorPin() == null || !request.getCollectorPin().equals(order.getCollectorPin())) {
                return PickupVerificationResponse.builder()
                        .valid(false)
                        .orderNumber(order.getOrderNumber())
                        .message("Invalid collector PIN")
                        .build();
            }
        }

        order.setStatus(OrderStatus.PICKED_UP);
        order.setDeliveryTimestamp(LocalDateTime.now());
        orderRepository.save(order);

        return PickupVerificationResponse.builder()
                .success(true)
                .valid(true)
                .order(mapToOrderResponse(order))
                .orderNumber(order.getOrderNumber())
                .dealTitle(order.getDealTitle())
                .userName(order.getUser() != null ? order.getUser().getFullName() : "Resident")
                .userFlat(order.getUser() != null ? order.getUser().getFlatNo() : "")
                .quantity(order.getQuantity())
                .pickupPoint(order.getPickupPoint())
                .message("Pickup verified successfully! Hand over item to resident.")
                .build();
    }

    @Transactional
    public GroupDealResponse createVendorDeal(Long communityId, AppUser user, CreateVendorDealRequest request) {
        requireVendorRole(user);
        if (user.getCommunity() == null || !Objects.equals(user.getCommunity().getId(), communityId)) {
            throw new org.springframework.security.access.AccessDeniedException("Vendor deal must belong to the vendor's community.");
        }
        if (request.getMrp().compareTo(request.getCurrentPrice()) < 0
                || request.getMrp().compareTo(request.getStandardPrice()) < 0
                || request.getTargetQty() < 1) {
            throw new IllegalArgumentException("MRP must not be below deal prices and target quantity must be positive.");
        }
        Community comm = user.getCommunity();
        GroupDeal deal = GroupDeal.builder()
                .community(comm)
                .title(request.getTitle())
                .category(request.getCategory())
                .description(request.getDescription())
                .imageUrl(request.getImageUrl() != null ? request.getImageUrl() : "https://images.unsplash.com/photo-1542838132-92c53300491e?w=800")
                .vendor(user.getFullName() != null ? user.getFullName() : "Community Vendor")
                .vendorId(user.getId() != null ? "VND-" + user.getId() : "VND-LOCAL")
                .vendorRating(null)
                .vendorVerified(false)
                .pricingModel(PricingModel.THRESHOLD)
                .pricingType(PricingType.QUANTITY)
                .mrp(request.getMrp())
                .standardPrice(request.getStandardPrice())
                .currentPrice(request.getCurrentPrice())
                .currentTierPrice(request.getCurrentPrice())
                .targetQty(request.getTargetQty() != null ? request.getTargetQty() : 50)
                .moqLabel("Min 10 orders")
                .dealStatus(DealStatus.OPEN)
                .dealEndsAt(request.getDealEndsAt() != null ? request.getDealEndsAt() : LocalDateTime.now().plusDays(7))
                .pickupPoint(request.getPickupPoint() != null ? request.getPickupPoint() : "Clubhouse Reception")
                .pickupDate(LocalDateTime.now().plusDays(8))
                .fulfillmentType(FulfillmentType.BOTH)
                .paymentType(PaymentType.FULL)
                .isTrending(true)
                .isAlmostUnlocked(false)
                .isFestivalDeal(false)
                .build();

        dealRepository.save(deal);
        return mapToDealResponse(deal);
    }

    public List<GroupOrderResponse> getUserOrders(Long userId) {
        return orderRepository.findByUserIdOrderByCreatedAtDesc(userId)
                .stream().map(this::mapToOrderResponse).collect(Collectors.toList());
    }

    public List<DemandResponse> getDemandBoard(Long communityId, Long userId) {
        if (communityId == null || userId == null) {
            throw new org.springframework.security.access.AccessDeniedException("An authenticated community member is required.");
        }
        List<CommunityDemand> demands = demandRepository.findByCommunityIdOrderByUpvotesCountDesc(communityId);
        if (demands.isEmpty()) return Collections.emptyList();
        Set<Long> votedIds = new HashSet<>(demandRepository.findVotedDemandIds(communityId, userId));
        return demands.stream().map(demand -> mapToDemandResponse(demand, votedIds.contains(demand.getId())))
                .collect(Collectors.toList());
    }

    @Transactional
    public DemandResponse createDemand(Long communityId, AppUser user, CreateDemandRequest request) {
        if (user == null || user.getId() == null || communityId == null || user.getCommunity() == null
                || !Objects.equals(communityId, user.getCommunity().getId())) {
            throw new org.springframework.security.access.AccessDeniedException("An authenticated community member is required.");
        }
        CommunityDemand demand = CommunityDemand.builder()
                .community(user.getCommunity())
                .createdByUser(user)
                .title(request.getTitle())
                .category(request.getCategory())
                .description(request.getDescription())
                .expectedQty(request.getExpectedQty() != null ? request.getExpectedQty() : 1)
                .preferredPriceMin(request.getPreferredPriceMin())
                .preferredPriceMax(request.getPreferredPriceMax())
                .preferredBrand(request.getPreferredBrand())
                .targetUpvotes(20)
                .build();

        demand = demandRepository.saveAndFlush(demand);
        // The initial interest belongs to the creator and must not be counted twice.
        demandRepository.insertVote(demand.getId(), user.getId());
        return mapToDemandResponse(demand, true);
    }

    @Transactional
    public void upvoteDemand(Long id, AppUser user) {
        CommunityDemand demand = demandRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new IllegalArgumentException("Demand not found: " + id));
        if (user == null || user.getId() == null || user.getCommunity() == null || demand.getCommunity() == null
                || !Objects.equals(user.getCommunity().getId(), demand.getCommunity().getId())) {
            throw new org.springframework.security.access.AccessDeniedException("Demand is outside the current community.");
        }
        if (demand.getStatus() != DemandStatus.OPEN) throw new IllegalStateException("Only open demands can be upvoted.");
        if (demandRepository.insertVote(id, user.getId()) == 0) return;
        demand.setUpvotesCount(demand.getUpvotesCount() + 1);
        demand.setInterestedResidents(demand.getInterestedResidents() + 1);
        demandRepository.save(demand);
    }

    private void requireOrderOwner(GroupBuyOrder order, AppUser user) {
        if (user == null || order.getUser() == null || !Objects.equals(order.getUser().getId(), user.getId())) {
            throw new org.springframework.security.access.AccessDeniedException("Only the order owner can perform this action.");
        }
    }

    private void requireOrderVendor(GroupBuyOrder order, AppUser user) {
        if (order.getDeal() == null || !isVendor(order.getDeal(), user)) {
            throw new org.springframework.security.access.AccessDeniedException("Only the order's vendor can perform this action.");
        }
    }

    private boolean isVendor(GroupDeal deal, AppUser user) {
        return user != null && hasVendorRole(user) && user.getId() != null
                && Objects.equals(deal.getVendorId(), "VND-" + user.getId())
                && deal.getCommunity() != null && user.getCommunity() != null
                && Objects.equals(deal.getCommunity().getId(), user.getCommunity().getId());
    }

    private void requireVendorRole(AppUser user) {
        if (!hasVendorRole(user)) {
            throw new org.springframework.security.access.AccessDeniedException("An assigned vendor role is required.");
        }
    }

    private boolean hasVendorRole(AppUser user) {
        if (user == null) return false;
        if ("VENDOR".equalsIgnoreCase(user.getRole())) return true;
        return user.effectiveUserRoles() != null && user.effectiveUserRoles().stream()
                .anyMatch(role -> role.getName() != null && "VENDOR".equalsIgnoreCase(role.getName()));
    }

    public CommunitySavingsResponse getCommunitySavings(Long communityId) {
        List<GroupBuyOrder> orders = orderRepository.findByCommunityIdOrderByCreatedAtDesc(communityId);
        List<GroupBuyOrder> paidOrders = orders.stream()
                .filter(order -> "PAID".equalsIgnoreCase(order.getPaymentStatus()))
                .collect(Collectors.toList());
        BigDecimal totalSavings = paidOrders.stream()
                .map(o -> o.getSavingsAmount() != null ? o.getSavingsAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal monthSavings = paidOrders.stream()
                .filter(order -> order.getCreatedAt() != null
                        && order.getCreatedAt().getYear() == LocalDateTime.now().getYear()
                        && order.getCreatedAt().getMonth() == LocalDateTime.now().getMonth())
                .map(order -> order.getSavingsAmount() != null ? order.getSavingsAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalSpend = paidOrders.stream()
                .map(GroupBuyOrder::getTotalAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        int activeDeals = (int) dealRepository.findByCommunityIdOrderByCreatedAtDesc(communityId).stream()
                .filter(deal -> deal.getDealStatus() == DealStatus.OPEN).count();

        return CommunitySavingsResponse.builder()
                .totalSavedThisMonth(monthSavings)
                .totalOrders(paidOrders.size())
                .activeDeals(activeDeals)
                .avgSavingPerOrder(paidOrders.isEmpty() ? BigDecimal.ZERO
                        : totalSavings.divide(BigDecimal.valueOf(paidOrders.size()), 2, RoundingMode.HALF_UP))
                .totalKgsBought(null)
                .topCategory(null)
                .totalSavedAllTime(totalSavings)
                .collectiveDiscountPercent(totalSpend.signum() == 0 ? 0.0
                        : totalSavings.multiply(BigDecimal.valueOf(100)).divide(totalSpend.add(totalSavings), 2, RoundingMode.HALF_UP).doubleValue())
                .heroMilestoneText("Verified paid group-buy savings: ₹" + totalSavings)
                .topDealsThisMonth(Collections.emptyList())
                .towerLeaderboard(Collections.emptyList())
                .build();
    }

    @Transactional
    public VendorOfferDto submitVendorOffer(Long demandId, AppUser vendorUser, SubmitVendorOfferRequest request) {
        requireVendorRole(vendorUser);
        CommunityDemand demand = demandRepository.findById(demandId)
                .orElseThrow(() -> new IllegalArgumentException("Demand not found: " + demandId));
        if (demand.getCommunity() == null || vendorUser.getCommunity() == null
                || !Objects.equals(demand.getCommunity().getId(), vendorUser.getCommunity().getId())
                || demand.getStatus() != DemandStatus.OPEN) {
            throw new IllegalStateException("Vendor offers require an open demand in the vendor's community.");
        }

        CommunityDemandOffer offer = CommunityDemandOffer.builder()
                .demand(demand)
                .vendorId(vendorUser.getId() != null ? "VND-" + vendorUser.getId() : "VND-LOCAL")
                .vendorName(vendorUser.getFullName() != null ? vendorUser.getFullName() : "Verified Supplier")
                .vendorRating(null)
                .vendorVerified(false)
                .offeredPrice(request.getOfferedPrice())
                .minimumQty(request.getMinimumQty())
                .maximumQty(request.getMaximumQty())
                .deliveryDate(request.getDeliveryDate())
                .terms(request.getTerms())
                .build();

        if (demand.getVendorOffers() == null) {
            demand.setVendorOffers(new ArrayList<>());
        }
        demand.getVendorOffers().add(offer);
        // Return the identity of this offer, not an unassigned transient child.
        entityManager.persist(offer);
        entityManager.flush();

        return mapToVendorOfferDto(offer);
    }

    @Transactional
    public GroupDealResponse acceptVendorOffer(Long demandId, Long offerId, AppUser user) {
        CommunityDemand demand = demandRepository.findByIdForUpdate(demandId)
                .orElseThrow(() -> new IllegalArgumentException("Demand not found: " + demandId));
        if (demand.getCreatedByUser() == null || !Objects.equals(demand.getCreatedByUser().getId(), user.getId())) {
            throw new org.springframework.security.access.AccessDeniedException("Only the resident who created this demand can accept an offer.");
        }
        if (demand.getStatus() != DemandStatus.OPEN) throw new IllegalStateException("This demand is already closed.");

        CommunityDemandOffer selectedOffer = demand.getVendorOffers().stream()
                .filter(o -> o.getId().equals(offerId))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Offer not found: " + offerId));

        demand.setStatus(DemandStatus.FULFILLED);
        demandRepository.save(demand);

        GroupDeal deal = GroupDeal.builder()
                .community(demand.getCommunity())
                .title(demand.getTitle())
                .category(demand.getCategory())
                .description("Community-sourced deal created from resident demand. Sourced by " + selectedOffer.getVendorName())
                .imageUrl("https://images.unsplash.com/photo-1542838132-92c53300491e?w=800")
                .vendor(selectedOffer.getVendorName())
                .vendorId(selectedOffer.getVendorId() != null ? selectedOffer.getVendorId() : "VND-LOCAL")
                .vendorRating(selectedOffer.getVendorRating())
                .vendorVerified(Boolean.TRUE.equals(selectedOffer.getVendorVerified()))
                .pricingModel(PricingModel.THRESHOLD)
                .pricingType(PricingType.QUANTITY)
                .mrp(selectedOffer.getOfferedPrice().multiply(new BigDecimal("1.30")).setScale(2, RoundingMode.HALF_UP))
                .standardPrice(selectedOffer.getOfferedPrice())
                .currentPrice(selectedOffer.getOfferedPrice())
                .currentTierPrice(selectedOffer.getOfferedPrice())
                .targetQty(selectedOffer.getMinimumQty())
                .moqLabel("MOQ " + selectedOffer.getMinimumQty() + " units")
                .dealStatus(DealStatus.OPEN)
                .dealEndsAt(LocalDateTime.now().plusDays(5))
                .pickupPoint("Community Clubhouse & Tower Lobby")
                .pickupDate(LocalDateTime.now().plusDays(8))
                .fulfillmentType(FulfillmentType.BOTH)
                .paymentType(PaymentType.FULL)
                .isTrending(true)
                .isAlmostUnlocked(false)
                .isFestivalDeal(false)
                .build();

        dealRepository.save(deal);
        return mapToDealResponse(deal);
    }

    public List<BuyingGroupDto> getTowerGroups(Long communityId, AppUser user) {
        Set<Long> joinedIds = user != null && buyingGroupMemberRepository != null
                ? buyingGroupMemberRepository.findByUserIdAndCommunityId(user.getId(), communityId)
                        .stream().map(BuyingGroupMember::getGroupId).collect(Collectors.toSet())
                : Collections.emptySet();
        return buyingGroupRepository.findByCommunityIdOrderByNameAsc(communityId)
                .stream()
                .map(group -> mapToBuyingGroupDto(group, joinedIds.contains(group.getId())))
                .collect(Collectors.toList());
    }

    @Transactional
    public BuyingGroupDto joinTowerGroup(Long groupId, Long communityId, AppUser user) {
        BuyingGroup group = buyingGroupRepository.findById(groupId)
                .orElseThrow(() -> new IllegalArgumentException("Tower group not found: " + groupId));
        if (!Objects.equals(group.getCommunityId(), communityId)) {
            throw new org.springframework.security.access.AccessDeniedException("Tower group is outside current community.");
        }
        if (buyingGroupMemberRepository.findByGroupIdAndUserId(groupId, user.getId()).isEmpty()) {
            buyingGroupMemberRepository.save(BuyingGroupMember.builder()
                    .groupId(groupId)
                    .userId(user.getId())
                    .communityId(communityId)
                    .joinedAt(LocalDateTime.now())
                    .build());
            int currentCount = group.getMemberCount() != null ? group.getMemberCount() : 0;
            group.setMemberCount(currentCount + 1);
            group = buyingGroupRepository.save(group);
        }
        return mapToBuyingGroupDto(group, true);
    }

    public List<MonthlyBasketDto> getMonthlyBaskets(Long communityId, AppUser user) {
        Set<Long> subscribedIds = user != null && monthlyBasketSubscriptionRepository != null
                ? monthlyBasketSubscriptionRepository.findByUserIdAndCommunityId(user.getId(), communityId)
                        .stream().map(MonthlyBasketSubscription::getBasketId).collect(Collectors.toSet())
                : Collections.emptySet();
        return monthlyBasketRepository.findByCommunityIdOrderByCreatedAtDesc(communityId)
                .stream()
                .map(basket -> mapToBasketDto(basket, subscribedIds.contains(basket.getId())))
                .collect(Collectors.toList());
    }

    @Transactional
    public MonthlyBasketDto joinMonthlyBasket(Long basketId, Long communityId, AppUser user) {
        MonthlyCommunityBasket basket = monthlyBasketRepository.findById(basketId)
                .orElseThrow(() -> new IllegalArgumentException("Monthly basket not found: " + basketId));
        if (!Objects.equals(basket.getCommunityId(), communityId)) {
            throw new org.springframework.security.access.AccessDeniedException("Monthly basket is outside current community.");
        }
        if (monthlyBasketSubscriptionRepository.findByBasketIdAndUserId(basketId, user.getId()).isEmpty()) {
            monthlyBasketSubscriptionRepository.save(MonthlyBasketSubscription.builder()
                    .basketId(basketId)
                    .userId(user.getId())
                    .communityId(communityId)
                    .subscribedAt(LocalDateTime.now())
                    .build());
            int committed = basket.getCommittedFamilies() != null ? basket.getCommittedFamilies() : 0;
            basket.setCommittedFamilies(committed + 1);
            basket.setUpdatedAt(LocalDateTime.now());
            basket = monthlyBasketRepository.save(basket);
        }
        return mapToBasketDto(basket, true);
    }

    public List<FestivalCampaignDto> getFestivalCampaigns(Long communityId) {
        List<GroupDeal> festivalDeals = dealRepository.findByCommunityIdAndIsFestivalDealTrue(communityId);
        if (festivalDeals.isEmpty()) {
            return Collections.emptyList();
        }
        Map<String, List<GroupDeal>> byCategory = festivalDeals.stream()
                .collect(Collectors.groupingBy(d -> d.getCategory() != null ? d.getCategory() : "FESTIVAL"));
        List<Map<String, Object>> categorySummaries = byCategory.entrySet().stream()
                .map(entry -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", entry.getKey().toLowerCase());
                    m.put("name", entry.getKey());
                    m.put("emoji", "🎉");
                    m.put("dealsCount", entry.getValue().size());
                    return m;
                })
                .collect(Collectors.toList());

        LocalDateTime earliestEnd = festivalDeals.stream()
                .map(GroupDeal::getDealEndsAt)
                .filter(Objects::nonNull)
                .min(LocalDateTime::compareTo)
                .orElse(LocalDateTime.now().plusDays(7));
        int daysRemaining = (int) Math.max(0, ChronoUnit.DAYS.between(LocalDateTime.now(), earliestEnd));

        return List.of(FestivalCampaignDto.builder()
                .id("festival-" + communityId)
                .name("Community Festival Bulk Buying")
                .tagline("Save more when celebrating together across " + festivalDeals.size() + " curated deals")
                .bannerImage(festivalDeals.get(0).getImageUrl())
                .festivalDate(earliestEnd.toLocalDate().toString())
                .daysRemaining(daysRemaining)
                .categories(categorySummaries)
                .build());
    }

    public List<BuyAgainItemDto> getBuyAgainSuggestions(Long communityId, AppUser user) {
        List<GroupBuyOrder> userOrders = orderRepository.findByUserIdOrderByCreatedAtDesc(user.getId());
        if (userOrders.isEmpty()) {
            return Collections.emptyList();
        }
        List<GroupDeal> communityDeals = dealRepository.findByCommunityIdOrderByCreatedAtDesc(communityId);
        Map<String, GroupDeal> activeDealsByTitle = communityDeals.stream()
                .filter(d -> d.getDealStatus() == DealStatus.OPEN || d.getDealStatus() == DealStatus.PUBLISHED || d.getDealStatus() == DealStatus.TARGET_REACHED)
                .collect(Collectors.toMap(
                        d -> d.getTitle().trim().toLowerCase(),
                        d -> d,
                        (existing, replacement) -> existing
                ));

        Map<String, GroupBuyOrder> latestByProduct = new LinkedHashMap<>();
        for (GroupBuyOrder order : userOrders) {
            String key = order.getDealTitle() != null ? order.getDealTitle().trim().toLowerCase() : String.valueOf(order.getId());
            latestByProduct.putIfAbsent(key, order);
        }

        List<BuyAgainItemDto> suggestions = new ArrayList<>();
        for (Map.Entry<String, GroupBuyOrder> entry : latestByProduct.entrySet()) {
            GroupBuyOrder order = entry.getValue();
            GroupDeal originalDeal = order.getDeal();
            GroupDeal activeMatch = activeDealsByTitle.get(entry.getKey());
            if (activeMatch == null && originalDeal != null && (originalDeal.getDealStatus() == DealStatus.OPEN || originalDeal.getDealStatus() == DealStatus.PUBLISHED || originalDeal.getDealStatus() == DealStatus.TARGET_REACHED)) {
                activeMatch = originalDeal;
            }
            long daysAgo = order.getCreatedAt() != null
                    ? Math.max(0, ChronoUnit.DAYS.between(order.getCreatedAt(), LocalDateTime.now()))
                    : 0;
            BigDecimal currentPrice = activeMatch != null
                    ? (activeMatch.getCurrentTierPrice() != null ? activeMatch.getCurrentTierPrice() : activeMatch.getCurrentPrice())
                    : null;
            BigDecimal savings = (currentPrice != null && order.getUnitPrice() != null && order.getUnitPrice().compareTo(currentPrice) > 0)
                    ? order.getUnitPrice().subtract(currentPrice)
                    : BigDecimal.ZERO;

            suggestions.add(BuyAgainItemDto.builder()
                    .id("ba-" + order.getId())
                    .dealId(activeMatch != null ? String.valueOf(activeMatch.getId()) : (originalDeal != null ? String.valueOf(originalDeal.getId()) : String.valueOf(order.getId())))
                    .title(order.getDealTitle())
                    .productName(order.getDealTitle())
                    .category(originalDeal != null ? originalDeal.getCategory() : "GROCERIES")
                    .imageUrl(originalDeal != null && originalDeal.getImageUrl() != null ? originalDeal.getImageUrl() : "")
                    .lastBoughtDaysAgo(daysAgo)
                    .lastPurchasedAt(order.getCreatedAt() != null ? order.getCreatedAt().toString() : null)
                    .lastPrice(order.getUnitPrice())
                    .currentPrice(currentPrice)
                    .currentDealPrice(currentPrice)
                    .groupBuyPrice(currentPrice)
                    .savings(savings)
                    .isAvailable(activeMatch != null)
                    .activeGroupBuyAvailable(activeMatch != null)
                    .build());
        }
        return suggestions;
    }

    public CommunityAiQueryResponse queryCommunityAi(Long communityId, String query) {
        String lower = query.toLowerCase();
        List<GroupDeal> deals = dealRepository.findByCommunityIdOrderByCreatedAtDesc(communityId);
        
        List<GroupDealResponse> matching = deals.stream()
                .filter(d -> d.getTitle().toLowerCase().contains(lower) || d.getCategory().toLowerCase().contains(lower) || lower.contains(d.getCategory().toLowerCase()))
                .map(this::mapToDealResponse)
                .collect(Collectors.toList());

        String explanation;
        if (!matching.isEmpty()) {
            explanation = "I found " + matching.size() + " active group buying deal(s) matching '" + query + "'. You can unlock extra discounts by ordering with your neighbors!";
        } else {
            explanation = "We don't have an active group deal for '" + query + "' yet, but you can post a Demand Request on the Community Demand Board. Once 20 neighbors upvote it, verified local suppliers will bid with wholesale pricing.";
        }

        return CommunityAiQueryResponse.builder()
                .query(query)
                .matchedDeals(matching)
                .matchedDemands(Collections.emptyList())
                .suggestedAction(!matching.isEmpty() ? "JOIN_DEAL" : "CREATE_DEMAND")
                .suggestedPrice(!matching.isEmpty() ? matching.get(0).getCurrentPrice() : null)
                .estimatedCommunitySavings(null)
                .confidenceScore(null)
                .explanation(explanation)
                .build();
    }

    // ── Mapping Helpers ───────────────────────────────────────────────────
    private GroupDealResponse mapToDealResponse(GroupDeal deal) {
        List<PriceTierDto> tiers = deal.getPriceTiers() != null
                ? deal.getPriceTiers().stream().map(t -> PriceTierDto.builder()
                        .minQty(t.getMinQty())
                        .maxQty(t.getMaxQty())
                        .price(t.getPrice())
                        .label(t.getLabel())
                        .build()).collect(Collectors.toList())
                : Collections.emptyList();

        long hoursRemaining = deal.getDealEndsAt() != null 
                ? Math.max(0, ChronoUnit.HOURS.between(LocalDateTime.now(), deal.getDealEndsAt())) 
                : 48;

        return GroupDealResponse.builder()
                .id(deal.getId() != null ? String.valueOf(deal.getId()) : null)
                .title(deal.getTitle())
                .category(deal.getCategory())
                .subCategory(deal.getSubCategory())
                .description(deal.getDescription())
                .imageUrl(deal.getImageUrl())
                .vendorName(deal.getVendor())
                .vendorId(deal.getVendorId())
                .vendorRating(deal.getVendorRating())
                .vendorVerified(deal.getVendorVerified())
                .pricingModel(deal.getPricingModel())
                .pricingType(deal.getPricingType())
                .mrp(deal.getMrp())
                .standardPrice(deal.getStandardPrice())
                .currentPrice(deal.getCurrentPrice())
                .currentTierPrice(deal.getCurrentTierPrice())
                .committedQty(deal.getCommittedQty())
                .targetQty(deal.getTargetQty())
                .currentParticipants(deal.getCurrentParticipants())
                .targetParticipants(deal.getTargetParticipants())
                .inventoryRemaining(deal.getInventoryRemaining())
                .moqLabel(deal.getMoqLabel())
                .dealStatus(deal.getDealStatus())
                .dealEndsAt(deal.getDealEndsAt())
                .hoursRemaining(hoursRemaining)
                .priceLockedAt(deal.getPriceLockedAt())
                .pickupPoint(deal.getPickupPoint())
                .pickupDate(deal.getPickupDate())
                .fulfillmentType(deal.getFulfillmentType())
                .paymentType(deal.getPaymentType())
                .isTrending(Boolean.TRUE.equals(deal.getIsTrending()))
                .isAlmostUnlocked(Boolean.TRUE.equals(deal.getIsAlmostUnlocked()))
                .isFestivalDeal(Boolean.TRUE.equals(deal.getIsFestivalDeal()))
                .priceTiers(tiers)
                .createdAt(deal.getCreatedAt())
                .build();
    }

    private GroupOrderResponse mapToOrderResponse(GroupBuyOrder order) {
        return GroupOrderResponse.builder()
                .id(order.getId())
                .commerceOrderId(order.getCommerceOrder() != null ? order.getCommerceOrder().getId() : null)
                .orderNumber(order.getOrderNumber())
                .dealId(order.getDeal() != null ? order.getDeal().getId() : null)
                .dealTitle(order.getDealTitle())
                .quantity(order.getQuantity())
                .unitPrice(order.getUnitPrice())
                .totalAmount(order.getTotalAmount())
                .savingsAmount(order.getSavingsAmount())
                .status(order.getStatus() != null ? order.getStatus().name() : "CONFIRMED")
                .paymentStatus(order.getPaymentStatus() != null ? order.getPaymentStatus() : "PAID")
                .paymentMethod(order.getPaymentMethod())
                .transactionId(order.getTransactionId())
                .qrToken(order.getQrToken())
                .pickupPoint(order.getPickupPoint())
                .pickupDate(order.getPickupDate())
                .deliveryAddress(order.getDeliveryAddress())
                .deliveryOtp(order.getDeliveryOtp())
                .deliveryPartnerName(order.getDeliveryPartnerName())
                .deliveryPartnerPhone(order.getDeliveryPartnerPhone())
                .trackingNumber(order.getTrackingNumber())
                .deliveryTimestamp(order.getDeliveryTimestamp())
                .refundAmount(order.getRefundAmount())
                .refundReason(order.getRefundReason())
                .tierPriceRefundAmount(order.getTierPriceRefundAmount())
                .collectorPin(order.getCollectorPin())
                .collectorName(order.getCollectorName())
                .collectorRelation(order.getCollectorRelation())
                .createdAt(order.getCreatedAt())
                .build();
    }

    private VendorSettlementResponse mapToSettlementResponse(GroupDealSettlement s) {
        return VendorSettlementResponse.builder()
                .id(s.getId())
                .dealId(s.getDeal() != null ? s.getDeal().getId() : null)
                .dealTitle(s.getDealTitle())
                .vendorId(s.getVendorId())
                .vendorName(s.getVendorName())
                .totalOrders(s.getTotalOrders())
                .totalQuantity(s.getTotalQuantity())
                .grossSalesAmount(s.getGrossSalesAmount())
                .platformCommissionRate(s.getPlatformCommissionRate())
                .platformCommissionAmount(s.getPlatformCommissionAmount())
                .communityReserveRate(s.getCommunityReserveRate())
                .communityReserveAmount(s.getCommunityReserveAmount())
                .tierRefundsTotal(s.getTierRefundsTotal())
                .netVendorPayout(s.getNetVendorPayout())
                .settlementStatus(s.getSettlementStatus())
                .payoutReference(s.getPayoutReference())
                .settledAt(s.getSettledAt())
                .createdAt(s.getCreatedAt())
                .build();
    }

    private DemandResponse mapToDemandResponse(CommunityDemand demand, boolean hasUpvoted) {
        List<VendorOfferDto> offers = demand.getVendorOffers() != null
                ? demand.getVendorOffers().stream().map(this::mapToVendorOfferDto).collect(Collectors.toList())
                : Collections.emptyList();

        return DemandResponse.builder()
                .id(String.valueOf(demand.getId()))
                .title(demand.getTitle())
                .category(demand.getCategory())
                .description(demand.getDescription())
                .interestedResidents(demand.getInterestedResidents())
                .expectedQty(demand.getExpectedQty())
                .upvotes(demand.getUpvotesCount())
                .targetUpvotes(demand.getTargetUpvotes())
                .hasUpvoted(hasUpvoted)
                .legacyUpvotes(demand.getLegacyUpvotesCount())
                .preferredPriceMin(demand.getPreferredPriceMin())
                .preferredPriceMax(demand.getPreferredPriceMax())
                .preferredBrand(demand.getPreferredBrand())
                .status(demand.getStatus())
                .vendorOffers(offers)
                .build();
    }

    private VendorOfferDto mapToVendorOfferDto(CommunityDemandOffer offer) {
        return VendorOfferDto.builder()
                .id(String.valueOf(offer.getId()))
                .demandId(offer.getDemand() != null ? String.valueOf(offer.getDemand().getId()) : null)
                .vendorId(offer.getVendorId())
                .vendorName(offer.getVendorName())
                .vendorRating(offer.getVendorRating())
                .vendorVerified(offer.getVendorVerified())
                .offeredPrice(offer.getOfferedPrice())
                .minimumQty(offer.getMinimumQty())
                .maximumQty(offer.getMaximumQty())
                .deliveryDate(offer.getDeliveryDate() != null ? offer.getDeliveryDate().toString() : null)
                .terms(offer.getTerms())
                .isBestValue(offer.getIsBestValue())
                .status("PROPOSED")
                .fulfillmentRate(98.5)
                .onTimeRate(96.0)
                .cancellationRate(0.5)
                .disputeRate(0.2)
                .qualityScore(4.9)
                .compositeScore(94)
                .scoringHighlights(List.of("Verified Gold Partner", "98.5% Fulfillment Rate"))
                .build();
    }

    private OrderReviewResponse mapToReviewResponse(OrderReview review) {
        return OrderReviewResponse.builder()
                .id(String.valueOf(review.getId()))
                .orderId(review.getOrderId())
                .dealId(review.getDealId())
                .residentName(review.getResidentName())
                .productRating(review.getProductRating())
                .deliveryRating(review.getDeliveryRating())
                .comment(review.getComment())
                .createdAt(review.getCreatedAt() != null ? review.getCreatedAt().toString() : null)
                .build();
    }

    private OrderDisputeResponse mapToDisputeResponse(OrderDispute dispute) {
        return OrderDisputeResponse.builder()
                .id(String.valueOf(dispute.getId()))
                .orderId(dispute.getOrderId())
                .dealId(dispute.getDealId())
                .dealTitle(dispute.getDealTitle())
                .residentName(dispute.getResidentName())
                .flat(dispute.getFlatNumber())
                .reason(dispute.getReason())
                .requestedResolution(dispute.getRequestedResolution())
                .claimAmount(dispute.getClaimAmount())
                .description(dispute.getDescription())
                .status(dispute.getStatus())
                .createdAt(dispute.getCreatedAt() != null ? dispute.getCreatedAt().toString() : null)
                .resolvedAt(dispute.getResolvedAt() != null ? dispute.getResolvedAt().toString() : null)
                .vendorResponse(dispute.getVendorResponse())
                .build();
    }

    private BuyingGroupDto mapToBuyingGroupDto(BuyingGroup group) {
        return mapToBuyingGroupDto(group, false);
    }

    private BuyingGroupDto mapToBuyingGroupDto(BuyingGroup group, boolean isJoined) {
        return BuyingGroupDto.builder()
                .id(group.getId())
                .communityId(group.getCommunityId())
                .name(group.getName())
                .tower(group.getTower() != null ? group.getTower() : group.getName())
                .towerName(group.getTower() != null ? group.getTower() : group.getName())
                .block(group.getBlock())
                .description(group.getDescription())
                .memberCount(group.getMemberCount())
                .membersCount(group.getMemberCount())
                .activeDealsCount(group.getActiveDealsCount())
                .totalSaved(group.getTotalSaved())
                .totalSavingsAmount(group.getTotalSaved())
                .topCategory("Society Essentials")
                .isMember(isJoined)
                .isJoined(isJoined)
                .build();
    }

    private MonthlyBasketDto mapToBasketDto(MonthlyCommunityBasket basket, boolean isSubscribed) {
        List<Map<String, Object>> parsedItems = Collections.emptyList();
        if (basket.getItemsJson() != null && !basket.getItemsJson().isBlank()) {
            try {
                parsedItems = objectMapper.readValue(basket.getItemsJson(), new TypeReference<List<Map<String, Object>>>() {});
            } catch (Exception ignored) {
                parsedItems = Collections.emptyList();
            }
        }
        int savingsPct = 0;
        if (basket.getMrpTotal() != null && basket.getMrpTotal().compareTo(BigDecimal.ZERO) > 0 && basket.getGroupPrice() != null) {
            savingsPct = basket.getMrpTotal().subtract(basket.getGroupPrice())
                    .multiply(BigDecimal.valueOf(100))
                    .divide(basket.getMrpTotal(), 0, RoundingMode.HALF_UP)
                    .intValue();
        }
        return MonthlyBasketDto.builder()
                .id(String.valueOf(basket.getId()))
                .name(basket.getName())
                .title(basket.getTitle() != null ? basket.getTitle() : basket.getName())
                .month(basket.getMonthLabel())
                .category(basket.getCategory())
                .tagline(basket.getTagline())
                .description(basket.getDescription())
                .imageUrl(basket.getImageUrl())
                .items(parsedItems)
                .mrpTotal(basket.getMrpTotal())
                .groupPrice(basket.getGroupPrice())
                .totalSavings(basket.getTotalSavings())
                .targetFamilies(basket.getTargetFamilies())
                .committedFamilies(basket.getCommittedFamilies())
                .enrolledFamilies(basket.getCommittedFamilies())
                .status(basket.getStatus())
                .deliveryDate(basket.getDeliveryDate())
                .cutoffDate(basket.getCutoffDate())
                .isSubscribed(isSubscribed)
                .savingsPct(savingsPct)
                .build();
    }
}
