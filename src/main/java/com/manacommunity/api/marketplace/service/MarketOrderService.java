package com.manacommunity.api.marketplace.service;

import com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand;
import com.manacommunity.api.cfbos.accounting.event.FinancialPostingEvent;
import com.manacommunity.api.cfbos.shared.enums.SourceModule;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.marketplace.dto.MarketCouponDto;
import com.manacommunity.api.marketplace.dto.MarketHandoverPassDto;
import com.manacommunity.api.marketplace.entity.MarketCoupon;
import com.manacommunity.api.marketplace.dto.MarketOrderRequest;
import com.manacommunity.api.marketplace.dto.MarketOrderResponse;
import com.manacommunity.api.marketplace.entity.MarketListing;
import com.manacommunity.api.marketplace.entity.MarketOrder;
import com.manacommunity.api.marketplace.entity.MarketOrderItem;
import com.manacommunity.api.marketplace.repository.MarketListingRepository;
import com.manacommunity.api.marketplace.repository.MarketOrderItemRepository;
import com.manacommunity.api.marketplace.repository.MarketOrderRepository;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class MarketOrderService {

    private final MarketOrderRepository orderRepository;
    private final MarketOrderItemRepository orderItemRepository;
    private final MarketListingRepository listingRepository;
    private final AppUserRepository userRepository;
    private final MarketHandoverSecurityService handoverSecurityService;
    private final MarketInventoryEngine inventoryEngine;
    private final MarketplaceSettlementService settlementService;
    private final MarketCouponService couponService;

    @Autowired(required = false)
    private ApplicationEventPublisher eventPublisher;

    public Page<MarketOrderResponse> getMyPurchases(Long buyerId, Long communityId, Pageable pageable) {
        return orderRepository.findByBuyerIdAndCommunityId(buyerId, communityId, pageable).map(this::toResponse);
    }

    public Page<MarketOrderResponse> getMySales(Long sellerId, Long communityId, Pageable pageable) {
        return orderRepository.findBySellerIdAndCommunityId(sellerId, communityId, pageable).map(this::toResponse);
    }

    public MarketOrderResponse getById(Long id) {
        return orderRepository.findById(id)
                .map(this::toResponse)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found with id: " + id));
    }

    @Transactional
    public MarketOrderResponse createOrder(MarketOrderRequest req, AppUser buyer, Community community) {
        AppUser seller = userRepository.findById(req.getSellerId())
                .orElseThrow(() -> new ResourceNotFoundException("Seller not found with id: " + req.getSellerId()));

        String orderNumber = "ORD-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyMMdd"))
                + "-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase();

        BigDecimal subtotal = BigDecimal.ZERO;

        BigDecimal deliveryFee = req.getDeliveryFee() != null ? req.getDeliveryFee().max(BigDecimal.ZERO) : BigDecimal.ZERO;
        MarketOrder.PaymentMethod payMethod = req.getPaymentMethod() != null ? req.getPaymentMethod() : MarketOrder.PaymentMethod.UPI;
        boolean cod = payMethod == MarketOrder.PaymentMethod.CASH_ON_HANDOVER;

        MarketOrder order = MarketOrder.builder()
                .orderNumber(orderNumber)
                .buyer(buyer)
                .seller(seller)
                .community(community)
                .status(cod ? MarketOrder.OrderStatus.CONFIRMED : MarketOrder.OrderStatus.PENDING)
                .subtotalAmount(BigDecimal.ZERO)
                .discountAmount(BigDecimal.ZERO)
                .deliveryFee(deliveryFee)
                .totalAmount(BigDecimal.ZERO)
                .paymentMethod(payMethod)
                .paymentStatus(MarketOrder.PaymentStatus.PENDING)
                .deliveryMode(req.getDeliveryMode() != null ? req.getDeliveryMode() : MarketOrder.DeliveryMode.DOORSTEP)
                .deliveryAddress(req.getDeliveryAddress())
                .notes(req.getNotes())
                .items(new ArrayList<>())
                .build();

        MarketOrder savedOrder = orderRepository.save(order);

        for (MarketOrderRequest.OrderItemRequest itemReq : req.getItems()) {
            MarketListing listing = listingRepository.findById(itemReq.getListingId())
                    .orElseThrow(() -> new ResourceNotFoundException("Listing not found with id: " + itemReq.getListingId()));
            if (community != null && listing.getCommunity() != null && !community.getId().equals(listing.getCommunity().getId())) {
                throw new IllegalArgumentException("Listing does not belong to active community");
            }
            if (itemReq.getQuantity() <= 0) {
                throw new IllegalArgumentException("Order item quantity must be positive");
            }
            BigDecimal unitPrice = listing.getPrice();
            if (unitPrice == null || unitPrice.compareTo(BigDecimal.ZERO) < 0) {
                throw new IllegalStateException("Listing has invalid price: " + listing.getId());
            }

            // Reserve stock per item
            inventoryEngine.reserveStock(listing.getId(), buyer.getId(), itemReq.getQuantity(), orderNumber);

            BigDecimal total = unitPrice.multiply(BigDecimal.valueOf(itemReq.getQuantity()));
            subtotal = subtotal.add(total);

            MarketOrderItem item = MarketOrderItem.builder()
                    .order(savedOrder)
                    .listing(listing)
                    .quantity(itemReq.getQuantity())
                    .unitPrice(unitPrice)
                    .totalPrice(total)
                    .build();

            savedOrder.getItems().add(orderItemRepository.save(item));
        }

        // The discount is whatever the coupon is worth on the server's own subtotal; the client's
        // figures are never trusted. An unusable code fails the whole order (and rolls back the
        // stock reserved above) rather than being quietly ignored.
        BigDecimal discount = BigDecimal.ZERO;
        if (req.getCouponCode() != null && !req.getCouponCode().isBlank()) {
            MarketCouponDto.Response coupon = couponService.redeemForOrder(
                    req.getCouponCode(), subtotal, community != null ? community.getId() : null);
            discount = coupon.getDiscountType() == MarketCoupon.DiscountType.FREE_DELIVERY
                    ? deliveryFee
                    : coupon.getCalculatedDiscount();
            savedOrder.setCouponCode(coupon.getCode());
        }

        BigDecimal serverTotal = subtotal.subtract(discount).add(deliveryFee).max(BigDecimal.ZERO);
        savedOrder.setDiscountAmount(discount);
        savedOrder.setSubtotalAmount(subtotal);
        savedOrder.setTotalAmount(serverTotal);
        savedOrder = orderRepository.save(savedOrder);

        // Commit stock reservations upon order placement
        inventoryEngine.commitReservation(savedOrder.getOrderNumber());

        // Create wallet settlement escrow entry only for online/prepaid orders; CASH_ON_HANDOVER is settled buyer->seller directly.
        if (!cod) {
            settlementService.createSettlementEntry(
                    savedOrder.getId(),
                    savedOrder.getOrderNumber(),
                    seller.getId(),
                    savedOrder.getTotalAmount()
            );
        }

        // Generate Security Gate Handover Pass
        MarketHandoverPassDto passDto = handoverSecurityService.generatePassForOrder(savedOrder);

        MarketOrderResponse response = toResponse(savedOrder);
        response.setPass(passDto);
        return response;
    }

    @Transactional
    public MarketOrderResponse updateStatus(Long orderId, String statusStr) {
        MarketOrder order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found with id: " + orderId));

        MarketOrder.OrderStatus status = MarketOrder.OrderStatus.valueOf(statusStr.toUpperCase());
        order.setStatus(status);

        if (status == MarketOrder.OrderStatus.DELIVERED || status == MarketOrder.OrderStatus.COMPLETED) {
            boolean cod = order.getPaymentMethod() == MarketOrder.PaymentMethod.CASH_ON_HANDOVER;
            if (!cod) {
                settlementService.releaseSettlementToSeller(order.getOrderNumber());
            } else {
                if (order.getPaymentStatus() != MarketOrder.PaymentStatus.PAID) {
                    order.setPaymentStatus(MarketOrder.PaymentStatus.PAID);
                }
                if (eventPublisher != null && order.getCommunity() != null
                        && order.getTotalAmount() != null && order.getTotalAmount().compareTo(BigDecimal.ZERO) > 0) {
                    BigDecimal commission = order.getTotalAmount()
                            .multiply(new BigDecimal("0.02")).setScale(2, RoundingMode.HALF_UP);
                    if (commission.compareTo(BigDecimal.ZERO) > 0) {
                        eventPublisher.publishEvent(new FinancialPostingEvent(FinancialPostingCommand.builder()
                                .communityId(order.getCommunity().getId())
                                .sourceModule(SourceModule.MARKETPLACE)
                                .sourceDocumentType("MARKET_COD_COMMISSION")
                                .sourceDocumentId(order.getId())
                                .postingType(FinancialPostingCommand.PostingType.PARTNER_COMMISSION_ACCRUED)
                                .paymentChannel(FinancialPostingCommand.PaymentChannel.PARTNER_RECEIVABLE)
                                .baseAmount(commission)
                                .entryDate(LocalDate.now())
                                .narration("Marketplace cash-on-handover commission for order " + order.getOrderNumber())
                                .build()));
                    }
                }
            }
        } else if (status == MarketOrder.OrderStatus.CANCELLED) {
            inventoryEngine.releaseReservation(order.getOrderNumber());
        }

        return toResponse(orderRepository.save(order));
    }

    public MarketOrderResponse toResponse(MarketOrder o) {
        List<MarketOrderResponse.OrderItemResponse> itemResponses = o.getItems() != null
                ? o.getItems().stream().map(i -> {
            String img = (i.getListing().getImages() != null && !i.getListing().getImages().isEmpty())
                    ? i.getListing().getImages().get(0).getUrl() : null;
            return MarketOrderResponse.OrderItemResponse.builder()
                    .id(i.getId())
                    .listingId(i.getListing().getId())
                    .listingTitle(i.getListing().getTitle())
                    .listingCategory(i.getListing().getCategory())
                    .imageUrl(img)
                    .quantity(i.getQuantity())
                    .unitPrice(i.getUnitPrice())
                    .totalPrice(i.getTotalPrice())
                    .build();
        }).collect(Collectors.toList())
                : List.of();

        return MarketOrderResponse.builder()
                .id(o.getId())
                .orderNumber(o.getOrderNumber())
                .buyerId(o.getBuyer().getId())
                .buyerName(o.getBuyer().getFullName() != null ? o.getBuyer().getFullName() : o.getBuyer().getEmail())
                .sellerId(o.getSeller().getId())
                .sellerName(o.getSeller().getFullName() != null ? o.getSeller().getFullName() : o.getSeller().getEmail())
                .communityId(o.getCommunity() != null ? o.getCommunity().getId() : null)
                .status(o.getStatus())
                .subtotalAmount(o.getSubtotalAmount())
                .discountAmount(o.getDiscountAmount())
                .deliveryFee(o.getDeliveryFee())
                .totalAmount(o.getTotalAmount())
                .couponCode(o.getCouponCode())
                .paymentMethod(o.getPaymentMethod())
                .paymentStatus(o.getPaymentStatus())
                .deliveryMode(o.getDeliveryMode())
                .deliveryAddress(o.getDeliveryAddress())
                .notes(o.getNotes())
                .items(itemResponses)
                .pass(handoverSecurityService.toDto(o.getHandoverPass()))
                .createdAt(o.getCreatedAt())
                .updatedAt(o.getUpdatedAt())
                .build();
    }
}
