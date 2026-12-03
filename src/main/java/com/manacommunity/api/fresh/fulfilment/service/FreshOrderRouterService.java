package com.manacommunity.api.fresh.fulfilment.service;

import com.manacommunity.api.commerce.core.model.*;
import com.manacommunity.api.commerce.core.repository.CommerceOrderItemRepository;
import com.manacommunity.api.commerce.core.repository.CommerceOrderRepository;
import com.manacommunity.api.fresh.catalog.model.*;
import com.manacommunity.api.fresh.catalog.repository.FreshProductCatalogProfileRepository;
import com.manacommunity.api.fresh.catalog.repository.FreshProductPricingRepository;
import com.manacommunity.api.fresh.city.model.FreshFulfilmentLocation;
import com.manacommunity.api.fresh.city.model.FulfilmentLocationType;
import com.manacommunity.api.fresh.fulfilment.dto.FulfilmentGroupDto;
import com.manacommunity.api.fresh.inventory.model.FreshProductStock;
import com.manacommunity.api.fresh.inventory.model.FreshStockReservation;
import com.manacommunity.api.fresh.inventory.repository.FreshProductStockRepository;
import com.manacommunity.api.fresh.inventory.service.FreshProductStockService;
import com.manacommunity.api.fresh.vendor.model.FreshVendorServiceArea;
import com.manacommunity.api.fresh.vendor.model.FreshVendorServiceZone;
import com.manacommunity.api.fresh.vendor.repository.FreshVendorServiceAreaRepository;
import com.manacommunity.api.fresh.vendor.repository.FreshVendorServiceZoneRepository;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.vendor.commerce.model.VendorProduct;
import com.manacommunity.api.vendor.commerce.model.VendorProductVariant;
import com.manacommunity.api.vendor.commerce.repository.VendorProductRepository;
import com.manacommunity.api.vendor.commerce.repository.VendorProductVariantRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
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

    public record RoutedCartItem(Long vendorProductId, String skuId, int quantity) {}

    /**
     * Returns unified storefront catalog for a community without exposing vendor identity or 1P/3P/Hybrid internals.
     */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> getUnifiedCatalog(Long communityId, FreshCategory categoryFilter, String search) {
        Set<Long> eligibleVendorIds = resolveEligibleVendorIds(communityId);
        List<VendorProduct> products = vendorProductRepository.findAll();
        Instant now = Instant.now();

        List<Map<String, Object>> catalog = new ArrayList<>();
        for (VendorProduct vp : products) {
            if (!"ACTIVE".equalsIgnoreCase(vp.getStatus())) continue;
            boolean inCommunity = vp.getCommunity() != null && vp.getCommunity().getId().equals(communityId);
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
            VendorProductVariant primaryVariant = variants.get(0);

            BigDecimal sellingPrice = pricingRepository.findActiveByProductId(vp.getId())
                    .map(FreshProductPricing::getResidentSellingPrice)
                    .orElse(primaryVariant.getDefaultCommunityPrice());

            BigDecimal totalAvailable = stockRepository.findBySkuId(primaryVariant.getSku()).stream()
                    .map(FreshProductStock::getAvailableQty)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);

            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", vp.getId());
            item.put("name", vp.getName());
            item.put("sku", primaryVariant.getSku());
            item.put("packSize", primaryVariant.getPackSize());
            item.put("price", sellingPrice);
            item.put("imageUrl", vp.getImageUrl());
            item.put("freshCategory", profile != null && profile.getFreshCategory() != null ? profile.getFreshCategory().name() : vp.getCategory());
            item.put("pricingMode", profile != null && profile.getPricingMode() != null ? profile.getPricingMode().name() : FreshPricingMode.PER_KG.name());
            item.put("shelfLifeHours", profile != null ? profile.getShelfLifeHours() : null);
            item.put("cutType", profile != null ? profile.getCutType() : null);
            item.put("gradeType", profile != null ? profile.getGradeType() : null);
            item.put("cutStyle", profile != null ? profile.getCutStyle() : null);
            item.put("availableStock", totalAvailable);
            item.put("inStock", totalAvailable.compareTo(BigDecimal.ZERO) > 0);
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
        if (items == null || items.isEmpty()) {
            throw new IllegalArgumentException("Cart cannot be empty.");
        }
        Community community = communityRepository.findById(communityId)
                .orElseThrow(() -> new IllegalArgumentException("Community not found: " + communityId));

        String orderNumber = "FRSH-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        String handoverOtp = String.format("%06d", SECURE_RANDOM.nextInt(900000) + 100000);

        List<FreshStockReservation> reservations = new ArrayList<>();
        List<CommerceOrderItem> orderItems = new ArrayList<>();
        BigDecimal subtotal = BigDecimal.ZERO;

        for (RoutedCartItem reqItem : items) {
            VendorProductVariant variant = variantRepository.findBySku(reqItem.skuId())
                    .orElseThrow(() -> new IllegalArgumentException("Unknown SKU: " + reqItem.skuId()));
            VendorProduct vp = variant.getProduct();
            BigDecimal qty = BigDecimal.valueOf(reqItem.quantity());

            FreshFulfilmentLocation chosenLocation = pickNearestLocationWithStock(reqItem.skuId(), community);
            FreshStockReservation reservation = stockService.reserveStock(
                    buyer, reqItem.skuId(), chosenLocation.getId(), qty, null);
            reservations.add(reservation);

            BigDecimal unitPrice = pricingRepository.findActiveByProductId(vp.getId())
                    .map(FreshProductPricing::getResidentSellingPrice)
                    .orElse(variant.getDefaultCommunityPrice());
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

        CommerceOrder order = CommerceOrder.builder()
                .orderNumber(orderNumber)
                .channel(CommerceChannel.MARKETPLACE)
                .buyer(buyer)
                .community(community)
                .channelReferenceId("MANA_FRESH")
                .status(CommerceOrderStatus.PENDING)
                .paymentMethod(paymentMethod != null ? paymentMethod : "WALLET")
                .paymentStatus("PENDING")
                .fulfillmentType("HOME_DELIVERY")
                .deliveryAddress(deliveryAddress)
                .pickupSlot(deliverySlot)
                .subtotalAmount(subtotal)
                .totalAmount(subtotal)
                .handoverOtp(handoverOtp)
                .qrToken("QR-MANA-" + orderNumber)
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
        response.put("totalAmount", savedOrder.getTotalAmount());
        response.put("handoverOtp", savedOrder.getHandoverOtp());
        response.put("fulfilmentGroups", fulfilmentGroups);
        return response;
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
                for (FreshVendorServiceZone vz : serviceZoneRepository.findByServiceZoneIdAndIsActiveTrue(c.getServiceZone().getId())) {
                    if (vz.getVendor() != null) ids.add(vz.getVendor().getId());
                }
            }
        });
        return ids;
    }
}
