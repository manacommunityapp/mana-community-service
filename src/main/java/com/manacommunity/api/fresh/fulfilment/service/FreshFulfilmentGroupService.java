package com.manacommunity.api.fresh.fulfilment.service;

import com.manacommunity.api.commerce.core.model.CommerceOrder;
import com.manacommunity.api.commerce.core.model.CommerceOrderItem;
import com.manacommunity.api.commerce.core.model.CommerceOrderStatus;
import com.manacommunity.api.commerce.core.repository.CommerceOrderItemRepository;
import com.manacommunity.api.commerce.core.repository.CommerceOrderRepository;
import com.manacommunity.api.exception.HandoverLockoutException;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.InvalidStateTransitionException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.fresh.catalog.model.DeliveryMode;
import com.manacommunity.api.fresh.catalog.model.FreshProductCatalogProfile;
import com.manacommunity.api.fresh.catalog.model.FulfilmentOwnerType;
import com.manacommunity.api.fresh.catalog.repository.FreshProductCatalogProfileRepository;
import com.manacommunity.api.fresh.fulfilment.dto.*;
import com.manacommunity.api.fresh.fulfilment.model.*;
import com.manacommunity.api.fresh.fulfilment.repository.*;
import com.manacommunity.api.fresh.security.FreshFulfilmentAccess;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.vendor.commerce.model.VendorProduct;
import com.manacommunity.api.vendor.commerce.repository.VendorProductRepository;
import com.manacommunity.api.vendor.entity.VmsVendor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class FreshFulfilmentGroupService {

    /** Wrong codes allowed before the handover locks, and how long the lock lasts. */
    static final int MAX_CODE_ATTEMPTS = 5;
    static final java.time.Duration CODE_LOCK = java.time.Duration.ofMinutes(15);

    private final FreshFulfilmentGroupRepository groupRepository;
    private final FreshFulfilmentItemRepository itemRepository;
    private final CommerceOrderRepository orderRepository;
    private final CommerceOrderItemRepository orderItemRepository;
    private final VendorProductRepository vendorProductRepository;
    private final FreshProductCatalogProfileRepository catalogProfileRepository;
    private final FreshFulfilmentAccess access;

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final Set<CommerceOrderStatus> CLOSED_ORDERS =
            EnumSet.of(CommerceOrderStatus.CANCELLED, CommerceOrderStatus.REFUNDED);

    /** Splits an order for a signed-in person, who must be an admin of its society or work for one of its vendors. */
    @Transactional
    public List<FulfilmentGroupDto> splitOrderIntoFulfilmentGroups(Long orderId, UserPrincipal principal) {
        splitOrderIntoFulfilmentGroups(orderId);
        // Nothing is kept if they turn out not to be allowed.
        return getFulfilmentGroupsByOrder(orderId, principal);
    }

    @Transactional
    public List<FulfilmentGroupDto> splitOrderIntoFulfilmentGroups(Long orderId) {
        CommerceOrder order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("CommerceOrder", orderId));

        List<FreshFulfilmentGroup> existingGroups = groupRepository.findByOrderId(orderId);
        if (!existingGroups.isEmpty()) {
            return existingGroups.stream().map(this::toGroupDto).collect(Collectors.toList());
        }

        List<CommerceOrderItem> orderItems = orderItemRepository.findByOrderId(orderId);
        if (orderItems.isEmpty()) {
            throw new IllegalStateException("Cannot split order without items: " + orderId);
        }

        // Group order items by (Vendor, FulfilmentOwnerType, DeliveryMode)
        Map<GroupPartitionKey, List<CommerceOrderItem>> partitions = new LinkedHashMap<>();

        for (CommerceOrderItem item : orderItems) {
            VendorProduct vp = resolveVendorProduct(item);
            FreshProductCatalogProfile profile = vp != null
                    ? catalogProfileRepository.findByVendorProductId(vp.getId()).orElse(null)
                    : null;

            Long vendorId = null;
            if (vp != null && vp.getVendor() != null) {
                vendorId = vp.getVendor().getId();
            } else if (order.getVendorId() != null) {
                try {
                    vendorId = Long.parseLong(order.getVendorId());
                } catch (NumberFormatException ignored) {}
            }

            FulfilmentOwnerType ownerType = FulfilmentOwnerType.VENDOR;
            DeliveryMode deliveryMode = DeliveryMode.VENDOR_DELIVERY;
            boolean coldChain = false;
            DietaryCategory dietaryCategory = DietaryCategory.VEGETARIAN;

            if (profile != null) {
                if (profile.getFulfilmentOwnerType() != null) {
                    ownerType = profile.getFulfilmentOwnerType();
                }
                if (profile.getDeliveryMode() != null) {
                    deliveryMode = profile.getDeliveryMode();
                }
                if (profile.getStorageInstruction() != null && profile.getStorageInstruction().toLowerCase().contains("cold")) {
                    coldChain = true;
                }
                if (profile.getCapabilityType() != null) {
                    dietaryCategory = profile.getCapabilityType().toDietaryCategory();
                }
            }

            GroupPartitionKey key = new GroupPartitionKey(vendorId, ownerType, deliveryMode, coldChain, dietaryCategory);
            partitions.computeIfAbsent(key, k -> new ArrayList<>()).add(item);
        }

        List<FreshFulfilmentGroup> createdGroups = new ArrayList<>();
        int groupIndex = 1;

        for (Map.Entry<GroupPartitionKey, List<CommerceOrderItem>> entry : partitions.entrySet()) {
            GroupPartitionKey key = entry.getKey();
            List<CommerceOrderItem> items = entry.getValue();

            VmsVendor vendor = null;
            if (items.get(0).getProductId() != null) {
                VendorProduct vp = resolveVendorProduct(items.get(0));
                if (vp != null) {
                    vendor = vp.getVendor();
                }
            }

            String otp = String.format("%06d", 100000 + RANDOM.nextInt(900000));
            String qrToken = "FFG-" + UUID.randomUUID().toString();
            String groupRef = "GRP-" + order.getOrderNumber() + "-" + groupIndex;

            BigDecimal subtotal = items.stream()
                    .map(CommerceOrderItem::getTotalPrice)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);

            FreshFulfilmentGroup group = FreshFulfilmentGroup.builder()
                    .groupReference(groupRef)
                    .order(order)
                    .groupNumber(groupIndex++)
                    .vendor(vendor)
                    .fulfilmentOwnerType(key.ownerType())
                    .deliveryMode(key.deliveryMode())
                    .status(FulfilmentGroupStatus.CREATED)
                    .requiresColdChain(key.requiresColdChain())
                    .dietaryCategory(key.dietaryCategory())
                    .handoverOtp(otp)
                    .qrCodeToken(qrToken)
                    .subtotalAmount(subtotal)
                    .totalWeightG(BigDecimal.ZERO)
                    .build();

            FreshFulfilmentGroup savedGroup = groupRepository.save(group);

            List<FreshFulfilmentItem> fulfilmentItems = new ArrayList<>();
            for (CommerceOrderItem orderItem : items) {
                VendorProduct vp = resolveVendorProduct(orderItem);
                BigDecimal qty = BigDecimal.valueOf(orderItem.getQuantity() != null ? orderItem.getQuantity() : 1);

                FreshFulfilmentItem fItem = FreshFulfilmentItem.builder()
                        .fulfilmentGroup(savedGroup)
                        .orderItem(orderItem)
                        .vendorProduct(vp)
                        .requestedQuantity(qty)
                        .pickedQuantity(qty)
                        .unitOfMeasure(orderItem.getPackSize() != null ? orderItem.getPackSize() : "UNIT")
                        .unitPrice(orderItem.getUnitPrice())
                        .billedPrice(orderItem.getTotalPrice())
                        .status(FulfilmentItemStatus.PENDING)
                        .build();

                fulfilmentItems.add(fItem);
            }

            itemRepository.saveAll(fulfilmentItems);
            savedGroup.setItems(fulfilmentItems);
            createdGroups.add(savedGroup);

            log.info("Order {} split into fulfilment group {} (Owner: {}, Mode: {})",
                    order.getOrderNumber(), groupRef, key.ownerType(), key.deliveryMode());
        }

        return createdGroups.stream().map(this::toGroupDto).collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<FulfilmentGroupDto> getFulfilmentGroupsByOrder(Long orderId) {
        return getFulfilmentGroupsByOrder(orderId, null);
    }

    @Transactional(readOnly = true)
    public List<FulfilmentGroupDto> getFulfilmentGroupsByOrder(Long orderId, UserPrincipal principal) {
        if (principal != null) {
            CommerceOrder order = orderRepository.findById(orderId)
                    .orElseThrow(() -> new ResourceNotFoundException("CommerceOrder", orderId));
            if (!access.isAdminFor(principal, order) && !access.isBuyer(principal, order)) {
                // A vendor sees only their own part of the order.
                List<FulfilmentGroupDto> own = groupRepository.findByOrderId(orderId).stream()
                        .filter(g -> access.isStaffOf(principal, g))
                        .map(g -> toGroupDto(g, principal))
                        .collect(Collectors.toList());
                if (own.isEmpty()) throw new AccessDeniedException("Access denied to order " + orderId);
                return own;
            }
        }
        return groupRepository.findByOrderId(orderId).stream()
                .map(g -> toGroupDto(g, principal))
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<FulfilmentGroupDto> getFulfilmentGroupsByVendor(Long vendorId, UserPrincipal principal) {
        return groupRepository.findByVendorId(vendorId).stream()
                .map(g -> toGroupDto(g, principal))
                .collect(Collectors.toList());
    }

    /** Deliveries due by today for the vendors this person works for, and those finished today. */
    @Transactional(readOnly = true)
    public List<VendorDeliveryDto> getMyDeliveries(UserPrincipal principal) {
        Set<Long> vendorIds = access.vendorIds(principal);
        if (vendorIds.isEmpty()) return List.of();
        LocalDate today = LocalDate.now(IST);
        return groupRepository.findByVendorIdInAndStatusNot(vendorIds, FulfilmentGroupStatus.CANCELLED).stream()
                .filter(g -> g.getOrder() != null && !CLOSED_ORDERS.contains(g.getOrder().getStatus()))
                .filter(g -> g.getStatus() == FulfilmentGroupStatus.DELIVERED
                        ? g.getDeliveredAt() != null && today.equals(LocalDate.ofInstant(g.getDeliveredAt(), IST))
                        : g.getOrder().getEstimatedDeliveryDate() == null || !g.getOrder().getEstimatedDeliveryDate().isAfter(today))
                .sorted(Comparator.comparing((FreshFulfilmentGroup g) -> Objects.toString(g.getOrder().getPickupSlot(), ""))
                        .thenComparing(g -> Objects.toString(g.getOrder().getDeliveryAddress(), "")))
                .map(this::toDelivery)
                .toList();
    }

    private VendorDeliveryDto toDelivery(FreshFulfilmentGroup group) {
        CommerceOrder order = group.getOrder();
        String items = group.getItems() == null ? "" : group.getItems().stream()
                .map(item -> item.getRequestedQuantity().stripTrailingZeros().toPlainString() + " x "
                        + (item.getVendorProduct() != null ? item.getVendorProduct().getName() : item.getOrderItem().getTitle()))
                .collect(Collectors.joining(", "));
        boolean cash = "COD".equalsIgnoreCase(order.getPaymentMethod());
        return new VendorDeliveryDto(
                group.getId(), order.getId(), order.getOrderNumber(),
                group.getVendor() != null ? group.getVendor().getBusinessName() : null,
                order.getBuyer() != null ? order.getBuyer().getFullName() : null,
                order.getDeliveryAddress(), order.getPickupSlot(), order.getEstimatedDeliveryDate(),
                order.getNotes(), items, cash ? group.getSubtotalAmount() : null,
                group.getStatus(), Boolean.TRUE.equals(group.getIsHandoverLocked()));
    }

    @Transactional(readOnly = true)
    public FulfilmentGroupDto getFulfilmentGroupById(Long groupId) {
        return getFulfilmentGroupById(groupId, null);
    }

    @Transactional(readOnly = true)
    public FulfilmentGroupDto getFulfilmentGroupById(Long groupId, UserPrincipal principal) {
        FreshFulfilmentGroup group = groupRepository.findById(groupId)
                .orElseThrow(() -> new ResourceNotFoundException("FreshFulfilmentGroup", groupId));
        if (principal != null) {
            if (!canView(principal, group)) {
                throw new AccessDeniedException("Access denied to fulfilment group " + groupId);
            }
        }
        return toGroupDto(group, principal);
    }

    private boolean canView(UserPrincipal principal, FreshFulfilmentGroup group) {
        return access.isAdminFor(principal, group.getOrder()) || access.isBuyer(principal, group.getOrder())
                || access.isStaffOf(principal, group) || isRunner(principal);
    }

    private static boolean isRunner(UserPrincipal principal) {
        return principal.getAuthorities() != null && principal.getAuthorities().stream()
                .anyMatch(a -> "ROLE_DELIVERY_PARTNER".equals(a.getAuthority()));
    }

    /** Vendors move their own deliveries along, but only the customer's code, or an admin, can mark one delivered. */
    @Transactional
    public FulfilmentGroupDto updateStatus(Long groupId, UpdateFulfilmentGroupStatusRequest req, UserPrincipal principal) {
        FreshFulfilmentGroup group = groupRepository.findById(groupId)
                .orElseThrow(() -> new ResourceNotFoundException("FreshFulfilmentGroup", groupId));
        access.requireCanManage(principal, group);
        if (req.getStatus() == FulfilmentGroupStatus.DELIVERED && !access.isAdminFor(principal, group.getOrder())) {
            throw new InvalidInputException("Enter the customer's handover code to mark this delivered.");
        }
        updateStatus(groupId, req);
        return toGroupDto(group, principal);
    }

    @Transactional
    public FulfilmentGroupDto updateStatus(Long groupId, UpdateFulfilmentGroupStatusRequest req) {
        FreshFulfilmentGroup group = groupRepository.findById(groupId)
                .orElseThrow(() -> new ResourceNotFoundException("FreshFulfilmentGroup", groupId));

        if (group.getStatus() == FulfilmentGroupStatus.CANCELLED) {
            throw new InvalidStateTransitionException("FreshFulfilmentGroup", "CANCELLED", req.getStatus().name());
        }
        if (group.getStatus() == FulfilmentGroupStatus.DELIVERED && req.getStatus() != FulfilmentGroupStatus.DELIVERED) {
            throw new InvalidStateTransitionException("FreshFulfilmentGroup", "DELIVERED", req.getStatus().name());
        }

        group.setStatus(req.getStatus());
        if (req.getTrackingReference() != null) {
            group.setTrackingReference(req.getTrackingReference());
        }

        Instant now = Instant.now();
        if (req.getStatus() == FulfilmentGroupStatus.DISPATCHED && group.getDispatchedAt() == null) {
            group.setDispatchedAt(now);
        } else if (req.getStatus() == FulfilmentGroupStatus.DELIVERED && group.getDeliveredAt() == null) {
            group.setDeliveredAt(now);
            if (group.getItems() != null) {
                group.getItems().forEach(it -> it.setStatus(FulfilmentItemStatus.PACKED));
            }
        }

        groupRepository.save(group);
        if (req.getStatus() == FulfilmentGroupStatus.DELIVERED) {
            settleOrder(group);
        }
        log.info("Fulfilment group {} updated to status {}", group.getGroupReference(), req.getStatus());
        return toGroupDto(group);
    }

    // Wrong codes must be counted even though the call fails.
    @Transactional(noRollbackFor = {InvalidInputException.class, HandoverLockoutException.class})
    public FulfilmentGroupDto verifyHandover(Long groupId, VerifyHandoverRequest req, UserPrincipal principal) {
        FreshFulfilmentGroup group = groupRepository.findById(groupId)
                .orElseThrow(() -> new ResourceNotFoundException("FreshFulfilmentGroup", groupId));
        if (!canView(principal, group)) {
            throw new AccessDeniedException("Access denied to fulfilment group " + groupId);
        }
        verifyHandover(groupId, req);
        return toGroupDto(group, principal);
    }

    @Transactional(noRollbackFor = {InvalidInputException.class, HandoverLockoutException.class})
    public FulfilmentGroupDto verifyHandover(Long groupId, VerifyHandoverRequest req) {
        FreshFulfilmentGroup group = groupRepository.findById(groupId)
                .orElseThrow(() -> new ResourceNotFoundException("FreshFulfilmentGroup", groupId));

        boolean locked = Boolean.TRUE.equals(group.getIsHandoverLocked())
                || (group.getFailedOtpAttempts() != null && group.getFailedOtpAttempts() >= MAX_CODE_ATTEMPTS);
        if (locked) {
            Instant until = group.getHandoverLockedUntil();
            Instant now = Instant.now();
            if (until != null && now.isBefore(until)) {
                long minutesLeft = Math.max(1, (java.time.Duration.between(now, until).toSeconds() + 59) / 60);
                throw new HandoverLockoutException(group.getGroupReference(),
                        group.getFailedOtpAttempts() != null ? group.getFailedOtpAttempts() : MAX_CODE_ATTEMPTS, MAX_CODE_ATTEMPTS, minutesLeft);
            }
            // The lock has run out (or is an old one with no end recorded): fresh tries, so the driver needs no admin.
            group.setIsHandoverLocked(false);
            group.setFailedOtpAttempts(0);
            group.setHandoverLockedUntil(null);
        }

        if (group.getStatus() == FulfilmentGroupStatus.CANCELLED) {
            throw new InvalidStateTransitionException("FreshFulfilmentGroup", "CANCELLED", "DELIVERED");
        }

        if (group.getStatus() == FulfilmentGroupStatus.DELIVERED) {
            log.info("Fulfilment group {} is already DELIVERED. Returning idempotently.", group.getGroupReference());
            return toGroupDto(group);
        }

        // Customers are shown the order's code, which is not the same as the group's own.
        boolean otpMatches = req.getOtp() != null && !req.getOtp().isBlank()
                && (matches(group.getHandoverOtp(), req.getOtp())
                || (group.getOrder() != null && matches(group.getOrder().getHandoverOtp(), req.getOtp())));
        boolean qrMatches = req.getQrCodeToken() != null && !req.getQrCodeToken().isBlank()
                && group.getQrCodeToken() != null && group.getQrCodeToken().trim().equals(req.getQrCodeToken().trim());

        if (!otpMatches && !qrMatches) {
            int attempts = (group.getFailedOtpAttempts() != null ? group.getFailedOtpAttempts() : 0) + 1;
            group.setFailedOtpAttempts(attempts);
            if (attempts >= MAX_CODE_ATTEMPTS) {
                group.setIsHandoverLocked(true);
                group.setHandoverLockedUntil(Instant.now().plus(CODE_LOCK));
                groupRepository.save(group);
                log.warn("Handover locked out for group {} after {} failed attempts", group.getGroupReference(), attempts);
                throw new HandoverLockoutException(group.getGroupReference(), attempts, MAX_CODE_ATTEMPTS, CODE_LOCK.toMinutes());
            }
            groupRepository.save(group);
            throw new InvalidInputException("Invalid OTP or QR token for handover verification (attempt " + attempts + "/" + MAX_CODE_ATTEMPTS + ")");
        }

        group.setHandoverLockedUntil(null);
        group.setFailedOtpAttempts(0);
        group.setStatus(FulfilmentGroupStatus.DELIVERED);
        group.setDeliveredAt(Instant.now());
        if (group.getItems() != null) {
            group.getItems().forEach(it -> it.setStatus(FulfilmentItemStatus.PACKED));
        }

        groupRepository.save(group);
        settleOrder(group);
        log.info("Fulfilment group {} successfully verified and DELIVERED via handover", group.getGroupReference());
        return toGroupDto(group);
    }

    /** The order is delivered (or partly) once its last delivery is. */
    private void settleOrder(FreshFulfilmentGroup group) {
        CommerceOrder order = group.getOrder();
        if (order != null && order.getId() != null
                && FreshOrderOutcome.settle(order, groupRepository.findByOrderId(order.getId()), CommerceOrderStatus.CANCELLED)) {
            orderRepository.save(order);
        }
    }

    private static boolean matches(String expected, String given) {
        return expected != null && !expected.isBlank() && expected.trim().equals(given.trim());
    }

    private VendorProduct resolveVendorProduct(CommerceOrderItem item) {
        if (item.getProductId() == null) return null;
        try {
            Long vpId = Long.parseLong(item.getProductId());
            return vendorProductRepository.findById(vpId).orElse(null);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    public FulfilmentGroupDto toGroupDto(FreshFulfilmentGroup group) {
        return toGroupDto(group, null);
    }

    public FulfilmentGroupDto toGroupDto(FreshFulfilmentGroup group, UserPrincipal principal) {
        List<FulfilmentItemDto> itemDtos = group.getItems() != null
                ? group.getItems().stream().map(this::toItemDto).collect(Collectors.toList())
                : Collections.emptyList();

        boolean canSeeOtp = false;
        if (principal == null) {
            canSeeOtp = true; // Fallback for unit tests and internal calls
        } else {
            canSeeOtp = access.isAdminFor(principal, group.getOrder()) || access.isBuyer(principal, group.getOrder());
        }

        Long communityId = (group.getOrder() != null && group.getOrder().getCommunity() != null)
                ? group.getOrder().getCommunity().getId()
                : null;

        return FulfilmentGroupDto.builder()
                .id(group.getId())
                .groupReference(group.getGroupReference())
                .orderId(group.getOrder() != null ? group.getOrder().getId() : null)
                .orderNumber(group.getOrder() != null ? group.getOrder().getOrderNumber() : null)
                .communityId(communityId)
                .groupNumber(group.getGroupNumber())
                .vendorId(group.getVendor() != null ? group.getVendor().getId() : null)
                .vendorBusinessName(group.getVendor() != null ? group.getVendor().getBusinessName() : null)
                .fulfilmentOwnerType(group.getFulfilmentOwnerType())
                .deliveryMode(group.getDeliveryMode())
                .status(group.getStatus())
                .fulfilmentLocationId(group.getFulfilmentLocation() != null ? group.getFulfilmentLocation().getId() : null)
                .fulfilmentLocationName(group.getFulfilmentLocation() != null ? group.getFulfilmentLocation().getName() : null)
                .targetDeliveryTime(group.getTargetDeliveryTime())
                .dispatchedAt(group.getDispatchedAt())
                .deliveredAt(group.getDeliveredAt())
                .trackingReference(group.getTrackingReference())
                .handoverOtp(canSeeOtp ? group.getHandoverOtp() : null)
                .qrCodeToken(canSeeOtp ? group.getQrCodeToken() : null)
                .subtotalAmount(group.getSubtotalAmount())
                .totalWeightG(group.getTotalWeightG())
                .requiresColdChain(group.getRequiresColdChain())
                .dietaryCategory(group.getDietaryCategory())
                .failedOtpAttempts(group.getFailedOtpAttempts())
                .isHandoverLocked(group.getIsHandoverLocked())
                .items(itemDtos)
                .createdAt(group.getCreatedAt())
                .updatedAt(group.getUpdatedAt())
                .build();
    }

    public FulfilmentItemDto toItemDto(FreshFulfilmentItem item) {
        return FulfilmentItemDto.builder()
                .id(item.getId())
                .fulfilmentGroupId(item.getFulfilmentGroup().getId())
                .orderItemId(item.getOrderItem().getId())
                .vendorProductId(item.getVendorProduct() != null ? item.getVendorProduct().getId() : null)
                .productName(item.getVendorProduct() != null ? item.getVendorProduct().getName() : item.getOrderItem().getTitle())
                .batchId(item.getBatch() != null ? item.getBatch().getId() : null)
                .batchNumber(item.getBatch() != null ? item.getBatch().getBatchNumber() : null)
                .requestedQuantity(item.getRequestedQuantity())
                .pickedQuantity(item.getPickedQuantity())
                .unitOfMeasure(item.getUnitOfMeasure())
                .unitPrice(item.getUnitPrice())
                .billedPrice(item.getBilledPrice())
                .isWeightAdjusted(item.getIsWeightAdjusted())
                .status(item.getStatus())
                .createdAt(item.getCreatedAt())
                .build();
    }

    private record GroupPartitionKey(
            Long vendorId,
            FulfilmentOwnerType ownerType,
            DeliveryMode deliveryMode,
            boolean requiresColdChain,
            DietaryCategory dietaryCategory
    ) {}
}
