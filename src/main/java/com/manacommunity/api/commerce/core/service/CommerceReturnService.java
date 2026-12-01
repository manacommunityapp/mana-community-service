package com.manacommunity.api.commerce.core.service;

import com.manacommunity.api.commerce.core.dto.CommerceReturnDto;
import com.manacommunity.api.commerce.core.dto.CommerceReturnRequest;
import com.manacommunity.api.commerce.core.model.CommerceOrder;
import com.manacommunity.api.commerce.core.model.CommerceOrderStatus;
import com.manacommunity.api.commerce.core.model.CommerceReturn;
import com.manacommunity.api.commerce.core.repository.CommerceOrderRepository;
import com.manacommunity.api.commerce.core.repository.CommerceReturnRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class CommerceReturnService {

    private final CommerceReturnRepository returnRepository;
    private final CommerceOrderRepository orderRepository;
    private final AppUserRepository userRepository;

    @Transactional
    public CommerceReturnDto createReturn(AppUser customer, CommerceReturnRequest req) {
        CommerceOrder order = orderRepository.findByOrderNumber(req.getOrderNumber())
                .orElseThrow(() -> new IllegalArgumentException("Order not found: " + req.getOrderNumber()));
        if (!order.getBuyer().getId().equals(customer.getId())) {
            throw new AccessDeniedException("Not your order.");
        }
        if (customer.getCommunity() == null || !customer.getCommunity().getId().equals(order.getCommunity().getId())) {
            throw new AccessDeniedException("Order is not in your community.");
        }
        if (returnRepository.existsByOrderIdAndStatusIn(order.getId(), List.of("REQUESTED", "APPROVED"))) {
            throw new IllegalStateException("This order already has an open return request.");
        }
        if (order.getStatus() != CommerceOrderStatus.DELIVERED && order.getStatus() != CommerceOrderStatus.COMPLETED) {
            throw new IllegalStateException("Returns can only be requested for delivered or completed orders.");
        }
        if (req.getRefundAmount() != null) {
            if (req.getRefundAmount().compareTo(order.getTotalAmount()) > 0) {
                throw new IllegalArgumentException("Requested refund cannot exceed the order total.");
            }
            if (!"PAID".equalsIgnoreCase(order.getPaymentStatus())) {
                throw new IllegalStateException("A refund can only be requested for a paid order.");
            }
        }

        CommerceReturn ret = CommerceReturn.builder()
                .returnCode("RET-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase())
                .order(order)
                .orderNumber(order.getOrderNumber())
                .customerUser(customer)
                .community(customer.getCommunity())
                .returnType(req.getReturnType() != null ? req.getReturnType().toUpperCase() : "RETURN")
                .reason(req.getReason().trim())
                .description(req.getDescription())
                .itemsJson(req.getItemsJson())
                .refundAmount(req.getRefundAmount())
                .build();

        return toDto(returnRepository.save(ret));
    }

    @Transactional(readOnly = true)
    public Page<CommerceReturnDto> getMyReturns(AppUser customer, Pageable pageable) {
        return returnRepository.findByCustomerUserIdOrderByCreatedAtDesc(customer.getId(), pageable)
                .map(this::toDto);
    }

    @Transactional(readOnly = true)
    public Page<CommerceReturnDto> getAdminReturns(AppUser admin, String status, Pageable pageable) {
        Long communityId = admin.getCommunity().getId();
        String normalizedStatus = status == null || status.isBlank() ? null : status.toUpperCase();
        if (normalizedStatus != null && !List.of("REQUESTED", "APPROVED", "REJECTED").contains(normalizedStatus)) {
            throw new IllegalArgumentException("Unsupported return status filter.");
        }
        return (normalizedStatus != null
                ? returnRepository.findByCommunityIdAndStatusOrderByCreatedAtDesc(communityId, normalizedStatus, pageable)
                : returnRepository.findByCommunityIdOrderByCreatedAtDesc(communityId, pageable)).map(this::toDto);
    }

    @Transactional
    public CommerceReturnDto resolveReturn(AppUser admin, String returnCode, String status, String adminNote) {
        CommerceReturn ret = returnRepository.findByReturnCode(returnCode)
                .orElseThrow(() -> new IllegalArgumentException("Return not found: " + returnCode));
        if (!ret.getCommunity().getId().equals(admin.getCommunity().getId())) {
            throw new AccessDeniedException("Return not in your community.");
        }
        String normalizedStatus = status == null ? "" : status.trim().toUpperCase();
        if (!RESOLUTION_STATUSES.contains(normalizedStatus)) {
            throw new IllegalArgumentException("Return resolution must be APPROVED or REJECTED.");
        }
        if (!"REQUESTED".equalsIgnoreCase(ret.getStatus())) {
            throw new IllegalStateException("Only requested returns can be resolved.");
        }
        ret.setStatus(normalizedStatus);
        ret.setAdminNote(adminNote);
        ret.setResolvedBy(admin);
        ret.setResolvedAt(LocalDateTime.now());
        ret.setUpdatedAt(LocalDateTime.now());
        return toDto(returnRepository.save(ret));
    }

    private CommerceReturnDto toDto(CommerceReturn r) {
        return CommerceReturnDto.builder()
                .id(r.getId()).returnCode(r.getReturnCode())
                .orderId(r.getOrder().getId()).orderNumber(r.getOrderNumber())
                .customerId(r.getCustomerUser().getId()).customerName(r.getCustomerUser().getFullName())
                .returnType(r.getReturnType()).reason(r.getReason())
                .description(r.getDescription()).itemsJson(r.getItemsJson())
                .refundAmount(r.getRefundAmount()).status(r.getStatus())
                .adminNote(r.getAdminNote())
                .resolvedByName(r.getResolvedBy() != null ? r.getResolvedBy().getFullName() : null)
                .resolvedAt(r.getResolvedAt() != null ? r.getResolvedAt().toString() : null)
                .createdAt(r.getCreatedAt() != null ? r.getCreatedAt().toString() : null)
                .build();
    }

    private static final List<String> RESOLUTION_STATUSES = List.of("APPROVED", "REJECTED");
}
