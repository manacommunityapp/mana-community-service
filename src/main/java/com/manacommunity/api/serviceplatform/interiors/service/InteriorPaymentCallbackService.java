package com.manacommunity.api.serviceplatform.interiors.service;

import com.manacommunity.api.serviceplatform.interiors.entity.InteriorPaymentEvent;
import com.manacommunity.api.serviceplatform.interiors.entity.InteriorPaymentMilestone;
import com.manacommunity.api.serviceplatform.interiors.repository.InteriorPaymentEventRepository;
import com.manacommunity.api.serviceplatform.interiors.repository.InteriorPaymentMilestoneRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Set;

/**
 * Idempotently marks an interiors payment milestone AUTHORIZED when a payment
 * gateway webhook or verification callback confirms payment capture.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class InteriorPaymentCallbackService {

    private static final String REF_INTERIORS_MILESTONE = "INTERIORS_MILESTONE";
    private static final Set<String> AUTHORIZABLE_STATUSES = Set.of("SCHEDULED", "PAYMENT_PENDING");

    private final InteriorPaymentMilestoneRepository milestoneRepository;
    private final InteriorPaymentEventRepository paymentEventRepository;

    @Transactional
    public void confirmPayment(String referenceType, Long referenceId,
                               String orderId, String paymentId, String gateway) {
        if (referenceType == null || referenceId == null) return;
        if (!REF_INTERIORS_MILESTONE.equalsIgnoreCase(referenceType.trim())) return;

        milestoneRepository.lockById(referenceId).ifPresentOrElse(
                milestone -> authorizeMilestone(milestone, orderId, paymentId, gateway),
                () -> log.warn("Interiors milestone {} not found for payment callback order={}", referenceId, orderId)
        );
    }

    private void authorizeMilestone(InteriorPaymentMilestone milestone, String orderId, String paymentId, String gateway) {
        if ("AUTHORIZED".equals(milestone.getStatus()) || "RELEASED".equals(milestone.getStatus())) {
            return;
        }
        if (!AUTHORIZABLE_STATUSES.contains(milestone.getStatus())) {
            log.warn("Skipping callback authorization for milestone {} in status={}", milestone.getId(), milestone.getStatus());
            return;
        }
        String normalizedGateway = gateway != null ? gateway.trim().toUpperCase(Locale.ROOT) : "ONLINE";
        if ("CASHFREE".equals(normalizedGateway) && orderId != null && !orderId.isBlank()) {
            milestone.setCashfreeManaOrderId(orderId);
        } else if ("RAZORPAY".equals(normalizedGateway)) {
            if (orderId != null && !orderId.isBlank()) milestone.setRazorpayOrderId(orderId);
            if (paymentId != null && !paymentId.isBlank()) milestone.setRazorpayPaymentId(paymentId);
        }
        milestone.setPaymentGateway(normalizedGateway);
        milestone.setStatus("AUTHORIZED");
        milestone.setAuthorizedAt(LocalDateTime.now());
        milestoneRepository.save(milestone);

        Long actorUserId = milestone.getServiceRequest() != null && milestone.getServiceRequest().getRequester() != null
                ? milestone.getServiceRequest().getRequester().getId()
                : (milestone.getProvider() != null && milestone.getProvider().getUser() != null
                        ? milestone.getProvider().getUser().getId()
                        : null);
        if (actorUserId != null) {
            paymentEventRepository.save(InteriorPaymentEvent.builder()
                    .milestone(milestone)
                    .actorUserId(actorUserId)
                    .eventType("AUTHORIZED")
                    .reference(normalizedGateway + ":" + (orderId != null ? orderId : ""))
                    .build());
        }
        log.info("Interiors milestone {} marked AUTHORIZED via {} order={}", milestone.getId(), normalizedGateway, orderId);
    }
}
