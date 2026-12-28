package com.manacommunity.api.fresh.fulfilment.service;

import com.manacommunity.api.commerce.core.model.*;
import com.manacommunity.api.commerce.core.repository.CommerceOrderItemRepository;
import com.manacommunity.api.commerce.core.repository.CommerceOrderRepository;
import com.manacommunity.api.food.entity.OrderRefund;
import com.manacommunity.api.food.service.OrderRefundService;
import com.manacommunity.api.fresh.catalog.model.*;
import com.manacommunity.api.fresh.catalog.repository.FreshProductCatalogProfileRepository;
import com.manacommunity.api.fresh.catalog.repository.FreshProductPricingRepository;
import com.manacommunity.api.fresh.city.dto.ServiceabilityResolutionDto;
import com.manacommunity.api.fresh.city.model.FreshFulfilmentLocation;
import com.manacommunity.api.fresh.city.model.FulfilmentLocationType;
import com.manacommunity.api.fresh.city.service.FreshCityService;
import com.manacommunity.api.fresh.fulfilment.dto.FulfilmentGroupDto;
import com.manacommunity.api.fresh.fulfilment.model.FreshFulfilmentGroup;
import com.manacommunity.api.fresh.fulfilment.model.FulfilmentGroupStatus;
import com.manacommunity.api.fresh.fulfilment.repository.FreshFulfilmentGroupRepository;
import com.manacommunity.api.fresh.inventory.model.FreshProductStock;
import com.manacommunity.api.fresh.inventory.model.FreshStockReservation;
import com.manacommunity.api.fresh.inventory.repository.FreshProductStockRepository;
import com.manacommunity.api.fresh.inventory.service.FreshProductStockService;
import com.manacommunity.api.fresh.vendor.model.FreshVendorServiceArea;
import com.manacommunity.api.fresh.vendor.model.FreshVendorServiceZone;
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
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.*;

/**
 * Unified resident storefront catalog + nearest-warehouse OrderRouter + automatic multi-vendor order splitting.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class FreshOrderRouterService {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final VendorProductRepository vendorProductRepository;
    private final VendorProductVariantRepository variantRepository;
    private final FreshProductCatalogProfileRepository catalogProfileRepository;
    private final FreshProductPricingRepository pricingRepository;
    private final FreshVendorServiceAreaRepository serviceAreaRepository;
    private final FreshVendorServiceZoneRepository serviceZoneRepository;
    private final FreshProductStockRepository stockRepository;
    private final FreshProductStockService stockService;
    private final FreshFulfilmentGroupService fulfilmentGroupService;
    private final CommerceOrderRepository commerceOrderRepository;
    private final CommerceOrderItemRepository orderItemRepository;
    private final CommunityRepository communityRepository;

    @Autowired(required = false)
    private ManaPayGatewayService manaPayGatewayService;

    @Autowired(required = false)
    private FreshCityService cityService;

    @Autowired(required = false)
    private OrderRefundService refundService;

    @Autowired(required = false)
    private FreshFulfilmentGroupRepository fulfilmentGroupRepository;

    public record RoutedCartItem(Long vendorProductId, String skuId, int quantity) {}

    /**
     * Returns unified storefront catalog for a community without exposing vendor identity or 1P/3P/Hybrid internals.
     */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> getUnifiedCatalog(Long communityId, FreshCategory categoryFilter, String search) {
        return buildCatalogForEligibleVendors(communityId, resolveEligibleVendorIds(communityId), categoryFilter, search);
    }

    /**
     * Zone-based unified catalog for independent-house / non-society buyers
     * resolved via postal code or coordinates rather than a residential community.
     */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> getUnifiedCatalogByZone(Long serviceZoneId, FreshCategory categoryFilter, String search) {
        return buildCatalogForEligibleVendors(null, resolveEligibleVendorIdsForZone(serviceZoneId), categoryFilter, search);
    }

    private List<Map<String, Object>> buildCatalogForEligibleVendors(
            Long communityId, Set<Long> eligibleVendorIds, FreshCategory categoryFilter, String search) {
        List<VendorProduct> products = vendorProductRepository.findAll();
        Instant now = Instant.now();

        List<Map<String, Object>> catalog = new ArrayList<>();
        for (VendorProduct vp : products) {
            if (!"ACTIVE".equalsIgnoreCase(vp.getStatus())) continue;
            boolean inCommunity = communityId != null && vp.getCommunity() != null && vp.getCommunity().getId().equals(communityId);
            boolean inServiceArea = vp.getVendor() != null && eligibleVendorIds.contains(vp.getVendor().getId());
            if (!inCommunity && !inServiceArea) continue;

            if (search != null && !search.isBlank() && !vp.getName().toLowerCase().contains(search.toLowerCase())) {
                continue;
            }

            FreshProductCatalogProfile profile = catalogProfileRepository.findByVendorProductId(vp.getId()).orElse(null);
            if (profile != null && (Boolean.TRUE.equals(profile.getAutoDelisted())
                    || (profile.getExpiryAt() != null && profile.getExpiryAt().isBefore(now)))) {
                continue;
            }
            if (categoryFilter != null && (profile == null || profile.getFreshCategory() != categoryFilter)) {
                continue;
            }

            List<VendorProductVariant> variants = vp.getVariants();
            if (variants == null || variants.isEmpty()) continue;

            BigDecimal activeSellingPrice = pricingRepository.findActiveByProductId(vp.getId())
                    .map(FreshProductPricing::getResidentSellingPrice)
                    .orElse(null);

            List<Map<String, Object>> variantDtos = new ArrayList<>();
            BigDecimal totalAvailable = BigDecimal.ZERO;
            VendorProductVariant primaryVariant = variants.get(0);
            BigDecimal primaryPrice = activeSellingPrice != null ? activeSellingPrice : primaryVariant.getDefaultCommunityPrice();
            BigDecimal primaryStock = BigDecimal.ZERO;
            boolean pickedInStockPrimary = false;

            for (VendorProductVariant variant : variants) {
                BigDecimal variantPrice = (variants.size() == 1 && activeSellingPrice != null)
                        ? activeSellingPrice
                        : (variant.getDefaultCommunityPrice() != null ? variant.getDefaultCommunityPrice() : activeSellingPrice);
                BigDecimal variantStock = stockRepository.findBySkuId(variant.getSku()).stream()
                        .map(FreshProductStock::getAvailableQty)
                        .reduce(BigDecimal.ZERO, BigDecimal::add);
                boolean variantInStock = variantStock.compareTo(BigDecimal.ZERO) > 0;
                totalAvailable = totalAvailable.add(variantStock);

                Map<String, Object> vDto = new LinkedHashMap<>();
                vDto.put("variantId", variant.getId());
                vDto.put("variantName", variant.getVariantName());
                vDto.put("sku", variant.getSku());
                vDto.put("packSize", variant.getPackSize());
                vDto.put("unitOfMeasure", variant.getUnitOfMeasure());
                vDto.put("price", variantPrice);
                vDto.put("mrp", variant.getMrp());
                vDto.put("availableStock", variantStock);
                vDto.put("inStock", variantInStock);
                variantDtos.add(vDto);

                if (!pickedInStockPrimary && variantInStock) {
                    primaryVariant = variant;
                    primaryPrice = variantPrice;
                    primaryStock = variantStock;
                    pickedInStockPrimary = true;
                }
            }
            if (!pickedInStockPrimary) {
                primaryStock = BigDecimal.ZERO;
            }

            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", vp.getId());
            item.put("name", vp.getName());
            item.put("sku", primaryVariant.getSku());
            item.put("packSize", primaryVariant.getPackSize());
            item.put("price", primaryPrice);
            item.put("primaryStock", primaryStock);
            item.put("imageUrl", vp.getImageUrl());
            item.put("freshCategory", profile != null && profile.getFreshCategory() != null ? profile.getFreshCategory().name() : vp.getCategory());
            item.put("pricingMode", profile != null && profile.getPricingMode() != null ? profile.getPricingMode().name() : FreshPricingMode.PER_KG.name());
            item.put("shelfLifeHours", profile != null ? profile.getShelfLifeHours() : null);
            item.put("cutType", profile != null ? profile.getCutType() : null);
            item.put("gradeType", profile != null ? profile.getGradeType() : null);
            item.put("cutStyle", profile != null ? profile.getCutStyle() : null);
            item.put("availableStock", totalAvailable);
            item.put("inStock", totalAvailable.compareTo(BigDecimal.ZERO) > 0);
            item.put("variants", variantDtos);
            catalog.add(item);
        }
        return catalog;
    }

    /**
     * Picks the nearest active warehouse/location with stock for each SKU, reserves atomically,
     * creates the parent CommerceOrder, and auto-splits it into vendor/delivery fulfilment groups.
     */
    @Transactional
    public Map<String, Object> routeAndCheckout(AppUser buyer, Long communityId, List<RoutedCartItem> items,
                                                String deliveryAddress, String deliverySlot, String paymentMethod) {
        return routeAndCheckoutInternal(buyer, communityId, null, null, null, items, deliveryAddress, deliverySlot, paymentMethod);
    }

    /**
     * Zone/PIN-based checkout for standalone non-resident buyers (independent houses,
     * villas, offices, hostels, pickup points) without requiring a residential community.
     */
    @Transactional
    public Map<String, Object> routeAndCheckoutByZone(AppUser buyer, String postalCode, Double lat, Double lng,
                                                      List<RoutedCartItem> items, String deliveryAddress,
                                                      String deliverySlot, String paymentMethod) {
        if ((postalCode == null || postalCode.isBlank()) && (lat == null || lng == null)) {
            throw new IllegalArgumentException("postalCode or coordinates are required for standalone checkout.");
        }
        return routeAndCheckoutInternal(buyer, null, postalCode, lat, lng, items, deliveryAddress, deliverySlot, paymentMethod);
    }

    private Map<String, Object> routeAndCheckoutInternal(AppUser buyer, Long communityId,
                                                         String postalCode, Double lat, Double lng,
                                                         List<RoutedCartItem> items,
                                                         String deliveryAddress, String deliverySlot, String paymentMethod) {
        if (items == null || items.isEmpty()) {
            throw new IllegalArgumentException("Cart cannot be empty.");
        }
        if (deliveryAddress == null || deliveryAddress.isBlank()) {
            throw new IllegalArgumentException("Delivery address is required.");
        }
        Community community = null;
        ServiceabilityResolutionDto serviceability;
        if (communityId != null) {
            community = communityRepository.findById(communityId)
                    .orElseThrow(() -> new IllegalArgumentException("Community not found: " + communityId));
            serviceability = cityService != null
                    ? cityService.resolveServiceability(null, communityId)
                    : null;
        } else {
            if (cityService == null) {
                throw new IllegalArgumentException("Serviceability lookup is unavailable for zone checkout.");
            }
            serviceability = cityService.resolveServiceability(postalCode, null, lat, lng);
            if (serviceability == null || !serviceability.isServiceable()) {
                throw new IllegalArgumentException("Delivery location is not currently serviceable by Mana Fresh.");
            }
        }

        String normalizedPaymentMethod = (paymentMethod != null && !paymentMethod.isBlank())
                ? paymentMethod.trim().toUpperCase()
                : "WALLET";
        if (serviceability != null && serviceability.isServiceable()) {
            List<String> allowed = serviceability.getAllowedPaymentMethods();
            if (allowed != null && !allowed.isEmpty()) {
                boolean methodAllowed = allowed.stream().anyMatch(m -> m.equalsIgnoreCase(normalizedPaymentMethod))
                        || ("MANA_PAY".equals(normalizedPaymentMethod) && allowed.stream().anyMatch(m -> "WALLET".equalsIgnoreCase(m)))
                        || ("RAZORPAY".equals(normalizedPaymentMethod) && allowed.stream().anyMatch(m -> "UPI".equalsIgnoreCase(m) || "CARD".equalsIgnoreCase(m)));
                if (!methodAllowed) {
                    throw new IllegalArgumentException("Payment method " + normalizedPaymentMethod + " is not enabled for " + serviceability.getCityName());
                }
            }
        }

        String orderNumber = "FRSH-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        String handoverOtp = String.format("%06d", SECURE_RANDOM.nextInt(900000) + 100000);

        List<FreshStockReservation> reservations = new ArrayList<>();
        List<CommerceOrderItem> orderItems = new ArrayList<>();
        BigDecimal subtotal = BigDecimal.ZERO;

        for (RoutedCartItem reqItem : items) {
            if (reqItem.quantity() <= 0) {
                throw new IllegalArgumentException("Quantity must be positive for SKU: " + reqItem.skuId());
            }
            VendorProductVariant variant = variantRepository.findBySku(reqItem.skuId())
                    .orElseThrow(() -> new IllegalArgumentException("Unknown SKU: " + reqItem.skuId()));
            VendorProduct vp = variant.getProduct();
            BigDecimal qty = BigDecimal.valueOf(reqItem.quantity());

            FreshFulfilmentLocation chosenLocation = pickNearestLocationWithStock(reqItem.skuId(), community);
            FreshStockReservation reservation = stockService.reserveStock(
                    buyer, reqItem.skuId(), chosenLocation.getId(), qty, null);
            reservations.add(reservation);

            BigDecimal unitPrice = (vp.getVariants() != null && vp.getVariants().size() == 1)
                    ? pricingRepository.findActiveByProductId(vp.getId())
                            .map(FreshProductPricing::getResidentSellingPrice)
                            .orElse(variant.getDefaultCommunityPrice())
                    : (variant.getDefaultCommunityPrice() != null
                            ? variant.getDefaultCommunityPrice()
                            : pricingRepository.findActiveByProductId(vp.getId())
                                    .map(FreshProductPricing::getResidentSellingPrice)
                                    .orElse(BigDecimal.ZERO));
            BigDecimal lineTotal = unitPrice.multiply(qty);
            subtotal = subtotal.add(lineTotal);

            orderItems.add(CommerceOrderItem.builder()
                    .productId(String.valueOf(vp.getId()))
                    .variantId(String.valueOf(variant.getId()))
                    .sku(variant.getSku())
                    .title(vp.getName())
                    .packSize(variant.getPackSize())
                    .unitPrice(unitPrice)
                    .quantity(reqItem.quantity())
                    .totalPrice(lineTotal)
                    .imageUrl(vp.getImageUrl())
                    .build());
        }

        BigDecimal deliveryFee = BigDecimal.ZERO;
        if (serviceability != null && serviceability.isServiceable()) {
            if (serviceability.getMinOrderAmount() != null
                    && subtotal.compareTo(serviceability.getMinOrderAmount()) < 0) {
                throw new IllegalArgumentException("Minimum order amount is ₹" + serviceability.getMinOrderAmount());
            }
            if (serviceability.getDeliveryFee() != null && serviceability.getDeliveryFee().compareTo(BigDecimal.ZERO) > 0) {
                boolean qualifiesFree = serviceability.getFreeDeliveryAbove() != null
                        && subtotal.compareTo(serviceability.getFreeDeliveryAbove()) >= 0;
                if (!qualifiesFree) {
                    deliveryFee = serviceability.getDeliveryFee();
                }
            }
        }
        BigDecimal totalAmount = subtotal.add(deliveryFee);

        CommerceOrderStatus initialStatus = CommerceOrderStatus.PENDING;
        String paymentStatus = "PENDING";
        String paymentReference = null;
        boolean paymentRequired = false;

        if ("WALLET".equals(normalizedPaymentMethod) || "MANA_PAY".equals(normalizedPaymentMethod)) {
            if (manaPayGatewayService != null) {
                paymentReference = manaPayGatewayService.initiatePayment(
                        buyer.getId(), communityId, totalAmount, "Mana Fresh Order " + orderNumber);
                paymentStatus = "PAID";
                initialStatus = CommerceOrderStatus.CONFIRMED;
            }
        } else if ("COD".equals(normalizedPaymentMethod)) {
            paymentStatus = "COD_PENDING";
            initialStatus = CommerceOrderStatus.CONFIRMED;
        } else {
            paymentRequired = true;
        }

        CommerceOrder order = CommerceOrder.builder()
                .orderNumber(orderNumber)
                .channel(CommerceChannel.MARKETPLACE)
                .buyer(buyer)
                .community(community)
                .channelReferenceId("MANA_FRESH")
                .status(initialStatus)
                .paymentMethod(normalizedPaymentMethod)
                .paymentStatus(paymentStatus)
                .fulfillmentType("HOME_DELIVERY")
                .deliveryAddress(deliveryAddress.trim())
                .pickupSlot(deliverySlot)
                .subtotalAmount(subtotal)
                .deliveryFee(deliveryFee)
                .totalAmount(totalAmount)
                .handoverOtp(handoverOtp)
                .qrToken(com.manacommunity.api.commerce.core.service.HandoverQr.newToken())
                .notes(paymentReference != null ? "PaymentRef: " + paymentReference : null)
                .items(orderItems)
                .build();
        orderItems.forEach(i -> i.setOrder(order));

        CommerceOrder savedOrder = commerceOrderRepository.save(order);
        orderItemRepository.saveAll(orderItems);

        for (FreshStockReservation res : reservations) {
            stockService.commitReservation(res.getReservationToken(), savedOrder.getId());
        }

        List<FulfilmentGroupDto> fulfilmentGroups = fulfilmentGroupService.splitOrderIntoFulfilmentGroups(savedOrder.getId());

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("orderId", savedOrder.getId());
        response.put("orderNumber", savedOrder.getOrderNumber());
        response.put("status", savedOrder.getStatus().name());
        response.put("paymentMethod", savedOrder.getPaymentMethod());
        response.put("paymentStatus", savedOrder.getPaymentStatus());
        response.put("paymentRequired", paymentRequired);
        if (paymentReference != null) {
            response.put("paymentReference", paymentReference);
        }
        response.put("subtotalAmount", savedOrder.getSubtotalAmount());
        response.put("deliveryFee", savedOrder.getDeliveryFee());
        response.put("totalAmount", savedOrder.getTotalAmount());
        response.put("handoverOtp", savedOrder.getHandoverOtp());
        response.put("fulfilmentGroups", fulfilmentGroups);
        return response;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getMyFreshOrders(Long buyerId) {
        return commerceOrderRepository.findByBuyerIdAndChannelReferenceIdOrderByCreatedAtDesc(buyerId, "MANA_FRESH")
                .stream()
                .map(o -> toOrderSummaryMap(o, false))
                .toList();
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getFreshOrderDetail(Long orderId, Long requesterId, boolean isAdmin) {
        CommerceOrder order = commerceOrderRepository.findById(orderId)
                .orElseThrow(() -> new IllegalArgumentException("Order not found: " + orderId));
        if (!"MANA_FRESH".equals(order.getChannelReferenceId())) {
            throw new IllegalArgumentException("Order is not a Mana Fresh storefront order: " + orderId);
        }
        if (!isAdmin && (order.getBuyer() == null || !Objects.equals(order.getBuyer().getId(), requesterId))) {
            throw new AccessDeniedException("You do not have access to order " + orderId);
        }
        return toOrderSummaryMap(order, true);
    }

    @Transactional
    public Map<String, Object> cancelFreshOrder(Long orderId, Long requesterId, boolean isAdmin, String reason) {
        CommerceOrder order = commerceOrderRepository.findById(orderId)
                .orElseThrow(() -> new IllegalArgumentException("Order not found: " + orderId));
        if (!"MANA_FRESH".equals(order.getChannelReferenceId())) {
            throw new IllegalArgumentException("Order is not a Mana Fresh storefront order: " + orderId);
        }
        if (!isAdmin && (order.getBuyer() == null || !Objects.equals(order.getBuyer().getId(), requesterId))) {
            throw new AccessDeniedException("You cannot cancel order " + orderId);
        }
        if (order.getStatus() != CommerceOrderStatus.PENDING && order.getStatus() != CommerceOrderStatus.CONFIRMED) {
            throw new IllegalStateException("Order in status " + order.getStatus() + " can no longer be cancelled.");
        }

        int releasedReservations = stockService.releaseCommittedStockForOrder(order.getId());
        if (fulfilmentGroupRepository != null) {
            for (FreshFulfilmentGroup grp : fulfilmentGroupRepository.findByOrderId(order.getId())) {
                if (grp.getStatus() != FulfilmentGroupStatus.DELIVERED && grp.getStatus() != FulfilmentGroupStatus.CANCELLED) {
                    grp.setStatus(FulfilmentGroupStatus.CANCELLED);
                    fulfilmentGroupRepository.save(grp);
                }
            }
        }

        boolean refunded = false;
        if ("PAID".equalsIgnoreCase(order.getPaymentStatus())) {
            if ("WALLET".equalsIgnoreCase(order.getPaymentMethod()) || "MANA_PAY".equalsIgnoreCase(order.getPaymentMethod())) {
                if (manaPayGatewayService != null) {
                    manaPayGatewayService.refundPayment(
                            order.getOrderNumber(), order.getBuyer().getId(), order.getTotalAmount(),
                            reason != null ? reason : "Resident cancelled Fresh order");
                    refunded = true;
                }
            } else if (refundService != null) {
                refundService.initiateRefund(
                        order.getCommunity().getId(), order.getId(), "FRESH",
                        order.getBuyer().getId(), OrderRefund.RefundTrigger.CANCELLED_BY_VENDOR,
                        order.getTotalAmount(), reason != null ? reason : "Resident cancelled Fresh order");
                refunded = true;
            }
            if (refunded) {
                order.setPaymentStatus("REFUNDED");
            }
        }

        order.setStatus(refunded ? CommerceOrderStatus.REFUNDED : CommerceOrderStatus.CANCELLED);
        order.setCancellationReason(reason != null ? reason : "Cancelled by resident");
        commerceOrderRepository.save(order);

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("orderId", order.getId());
        res.put("orderNumber", order.getOrderNumber());
        res.put("status", order.getStatus().name());
        res.put("paymentStatus", order.getPaymentStatus());
        res.put("releasedStockReservations", releasedReservations);
        res.put("refunded", refunded);
        return res;
    }

    private Map<String, Object> toOrderSummaryMap(CommerceOrder order, boolean includeGroups) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("orderId", order.getId());
        map.put("orderNumber", order.getOrderNumber());
        map.put("status", order.getStatus() != null ? order.getStatus().name() : null);
        map.put("paymentMethod", order.getPaymentMethod());
        map.put("paymentStatus", order.getPaymentStatus());
        map.put("deliveryAddress", order.getDeliveryAddress());
        map.put("deliverySlot", order.getPickupSlot());
        map.put("subtotalAmount", order.getSubtotalAmount());
        map.put("deliveryFee", order.getDeliveryFee());
        map.put("totalAmount", order.getTotalAmount());
        map.put("handoverOtp", order.getHandoverOtp());
        map.put("qrToken", order.getQrToken());
        map.put("cancellationReason", order.getCancellationReason());
        map.put("createdAt", order.getCreatedAt() != null ? order.getCreatedAt().toString() : null);

        List<Map<String, Object>> items = new ArrayList<>();
        if (order.getItems() != null) {
            for (CommerceOrderItem i : order.getItems()) {
                Map<String, Object> itemMap = new LinkedHashMap<>();
                itemMap.put("productId", i.getProductId());
                itemMap.put("variantId", i.getVariantId());
                itemMap.put("sku", i.getSku());
                itemMap.put("title", i.getTitle());
                itemMap.put("packSize", i.getPackSize());
                itemMap.put("quantity", i.getQuantity());
                itemMap.put("unitPrice", i.getUnitPrice());
                itemMap.put("totalPrice", i.getTotalPrice());
                items.add(itemMap);
            }
        }
        map.put("items", items);
        if (includeGroups && fulfilmentGroupService != null) {
            map.put("fulfilmentGroups", fulfilmentGroupService.splitOrderIntoFulfilmentGroups(order.getId()));
        }
        return map;
    }

    /**
     * Selects the nearest active FulfilmentLocation holding >= 1 unit of requested SKU.
     */
    public FreshFulfilmentLocation pickNearestLocationWithStock(String skuId, Community community) {
        List<FreshProductStock> candidates = stockRepository.findAvailableStockForSku(skuId, BigDecimal.ONE);
        if (candidates.isEmpty()) {
            throw new com.manacommunity.api.fresh.inventory.service.FreshOutOfStockException(
                    skuId, stockService.findSubstitutesForSku(skuId));
        }

        return candidates.stream()
                .min(Comparator.comparingDouble(s -> locationScoreKm(s.getLocation(), community)))
                .map(FreshProductStock::getLocation)
                .orElseThrow();
    }

    private double locationScoreKm(FreshFulfilmentLocation loc, Community community) {
        if (community != null && community.getLatitude() != null && community.getLongitude() != null
                && loc.getLatitude() != null && loc.getLongitude() != null) {
            return haversineKm(community.getLatitude(), community.getLongitude(), loc.getLatitude(), loc.getLongitude());
        }
        // Deterministic fallback: zone match + hub preference order
        double zonePenalty = (community != null && community.getServiceZone() != null && loc.getZone() != null
                && Objects.equals(community.getServiceZone().getId(), loc.getZone().getId())) ? 0.0 : 50.0;
        double typeScore = switch (loc.getLocationType()) {
            case DARK_STORE -> 1.0;
            case MANA_HUB -> 2.0;
            case VENDOR_FACILITY -> 3.0;
            case COLLECTION_POINT -> 4.0;
            case PICKUP_POINT -> 5.0;
        };
        return zonePenalty + typeScore;
    }

    private double haversineKm(double lat1, double lon1, double lat2, double lon2) {
        double r = 6371.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return r * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    private Set<Long> resolveEligibleVendorIds(Long communityId) {
        Set<Long> ids = new HashSet<>();
        for (FreshVendorServiceArea area : serviceAreaRepository.findByCommunityIdAndIsActiveTrue(communityId)) {
            if (area.getVendor() != null) ids.add(area.getVendor().getId());
        }
        communityRepository.findById(communityId).ifPresent(c -> {
            if (c.getServiceZone() != null) {
                ids.addAll(resolveEligibleVendorIdsForZone(c.getServiceZone().getId()));
            }
        });
        return ids;
    }

    private Set<Long> resolveEligibleVendorIdsForZone(Long serviceZoneId) {
        if (serviceZoneId == null) return Set.of();
        Set<Long> ids = new HashSet<>();
        for (FreshVendorServiceZone vz : serviceZoneRepository.findByServiceZoneIdAndIsActiveTrue(serviceZoneId)) {
            if (vz.getVendor() != null) ids.add(vz.getVendor().getId());
        }
        return ids;
    }
}
