package com.manacommunity.api.finance.service;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.finance.controller.RechargeController.MobileOperatorDto;
import com.manacommunity.api.finance.controller.RechargeController.RechargeInitiateRequest;
import com.manacommunity.api.finance.controller.RechargeController.RechargePlanDto;
import com.manacommunity.api.finance.controller.RechargeController.RechargeResponse;
import com.manacommunity.api.finance.entity.RechargeTransaction;
import com.manacommunity.api.finance.repository.RechargeTransactionRepository;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class RechargeService {

    private final RechargeTransactionRepository rechargeRepository;

    private static final List<RechargePlanDto> JIO_PLANS = List.of(
        RechargePlanDto.builder().id("JIO-239").operatorId("JIO").category("POPULAR").price(239).validity("28 days").data("1.5 GB/day").calls("Unlimited").sms("100/day").description("Standard daily data pack").isBestSeller(true).build(),
        RechargePlanDto.builder().id("JIO-299").operatorId("JIO").category("UNLIMITED").price(299).validity("28 days").data("2 GB/day").calls("Unlimited").sms("100/day").description("Extra data for heavy users").isRecommended(true).build(),
        RechargePlanDto.builder().id("JIO-479").operatorId("JIO").category("DATA").price(479).validity("56 days").data("1.5 GB/day").calls("Unlimited").sms("100/day").description("2-month pack").build(),
        RechargePlanDto.builder().id("JIO-719").operatorId("JIO").category("VALIDITY").price(719).validity("84 days").data("1.5 GB/day").calls("Unlimited").sms("100/day").description("3-month plan").build(),
        RechargePlanDto.builder().id("JIO-2879").operatorId("JIO").category("VALIDITY").price(2879).validity("365 days").data("2 GB/day").calls("Unlimited").sms("100/day").description("Annual plan - best per-day value").build()
    );

    private static final List<RechargePlanDto> AIRTEL_PLANS = List.of(
        RechargePlanDto.builder().id("AIRTEL-249").operatorId("AIRTEL").category("POPULAR").price(249).validity("28 days").data("2 GB/day").calls("Unlimited").sms("100/day").description("Airtel Wynk + HelloTunes included").isBestSeller(true).build(),
        RechargePlanDto.builder().id("AIRTEL-299").operatorId("AIRTEL").category("UNLIMITED").price(299).validity("28 days").data("3 GB/day").calls("Unlimited").sms("100/day").description("Max data with Airtel XStream").isRecommended(true).build(),
        RechargePlanDto.builder().id("AIRTEL-479").operatorId("AIRTEL").category("DATA").price(479).validity("56 days").data("2 GB/day").calls("Unlimited").sms("100/day").description("2-month pack with OTT benefits").build(),
        RechargePlanDto.builder().id("AIRTEL-3599").operatorId("AIRTEL").category("VALIDITY").price(3599).validity("365 days").data("2.5 GB/day").calls("Unlimited").sms("100/day").description("Annual plan + Amazon Prime").build()
    );

    private static final List<RechargePlanDto> VI_PLANS = List.of(
        RechargePlanDto.builder().id("VI-239").operatorId("VI").category("POPULAR").price(239).validity("28 days").data("1.5 GB/day").calls("Unlimited").sms("100/day").description("Vi Movies & TV included").isBestSeller(true).build(),
        RechargePlanDto.builder().id("VI-299").operatorId("VI").category("UNLIMITED").price(299).validity("28 days").data("2.5 GB/day").calls("Unlimited").sms("100/day").description("Weekend Data Rollover benefit").isRecommended(true).build(),
        RechargePlanDto.builder().id("VI-719").operatorId("VI").category("VALIDITY").price(719).validity("84 days").data("1.5 GB/day").calls("Unlimited").sms("100/day").description("Quarterly plan").build()
    );

    private static final List<RechargePlanDto> BSNL_PLANS = List.of(
        RechargePlanDto.builder().id("BSNL-197").operatorId("BSNL").category("POPULAR").price(197).validity("26 days").data("2 GB/day").calls("Unlimited").sms("100/day").description("BSNL STV 197 daily data pack").isBestSeller(true).build(),
        RechargePlanDto.builder().id("BSNL-247").operatorId("BSNL").category("UNLIMITED").price(247).validity("30 days").data("2 GB/day").calls("Unlimited").sms("100/day").description("Monthly all-in-one pack").isRecommended(true).build()
    );

    private static final List<RechargePlanDto> MTNL_PLANS = List.of(
        RechargePlanDto.builder().id("MTNL-199").operatorId("MTNL").category("POPULAR").price(199).validity("28 days").data("1 GB/day").calls("Unlimited local + STD").sms("100/day").description("Mumbai/Delhi pack").isBestSeller(true).build()
    );

    private static final Map<String, List<RechargePlanDto>> PLAN_CATALOGUE = Map.of(
        "JIO", JIO_PLANS,
        "AIRTEL", AIRTEL_PLANS,
        "VI", VI_PLANS,
        "BSNL", BSNL_PLANS,
        "MTNL", MTNL_PLANS
    );

    private static final List<MobileOperatorDto> OPERATOR_CATALOGUE = List.of(
        MobileOperatorDto.builder().id("JIO").name("Reliance Jio").shortName("Jio").icon("🔵").logoColor("#0066CC").circles(List.of("All India")).build(),
        MobileOperatorDto.builder().id("AIRTEL").name("Bharti Airtel").shortName("Airtel").icon("🔴").logoColor("#E40000").circles(List.of("All India")).build(),
        MobileOperatorDto.builder().id("VI").name("Vi (Vodafone Idea)").shortName("Vi").icon("🟣").logoColor("#EE0066").circles(List.of("All India")).build(),
        MobileOperatorDto.builder().id("BSNL").name("BSNL").shortName("BSNL").icon("🟢").logoColor("#1B6CA8").circles(List.of("All India")).build(),
        MobileOperatorDto.builder().id("MTNL").name("MTNL").shortName("MTNL").icon("⚫").logoColor("#333333").circles(List.of("Mumbai", "Delhi")).build()
    );

    public List<MobileOperatorDto> getOperators() {
        return OPERATOR_CATALOGUE;
    }

    public List<RechargePlanDto> getPlans(String operatorId) {
        String key = operatorId != null ? operatorId.trim().toUpperCase() : "JIO";
        return PLAN_CATALOGUE.getOrDefault(key, List.of());
    }

    @Transactional
    public RechargeResponse initiateRecharge(AppUser user, RechargeInitiateRequest request) {
        String operatorId = request.getOperatorId().trim().toUpperCase();
        List<RechargePlanDto> plans = PLAN_CATALOGUE.get(operatorId);
        if (plans == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported mobile operator");
        }
        RechargePlanDto plan = plans.stream()
            .filter(candidate -> candidate.getId().equalsIgnoreCase(request.getPlanId().trim()))
            .findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Plan is not available for this operator"));
        if (Double.compare(request.getAmount(), plan.getPrice().doubleValue()) != 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Amount does not match the selected plan");
        }

        String tr = "MANA-RCH-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase();
        Long communityId = user.getCommunity() != null ? user.getCommunity().getId() : null;

        RechargeTransaction txn = RechargeTransaction.builder()
            .transactionId(tr)
            .userId(user.getId())
            .communityId(communityId)
            .mobileNumber(request.getMobileNumber())
            .operatorId(operatorId)
            .circle(request.getCircle())
            .planId(plan.getId())
            .planDescription(plan.getDescription())
            .rechargeType(request.getRechargeType())
            .amount(BigDecimal.valueOf(plan.getPrice()))
            .status("PENDING")
            .build();
        rechargeRepository.save(txn);

        return toResponse(txn);
    }

    @Transactional
    public RechargeResponse verifyRechargePayment(AppUser user, String transactionId, String paymentReference, boolean success) {
        RechargeTransaction txn = rechargeRepository.findByTransactionIdAndUserId(transactionId, user.getId())
            .orElseThrow(() -> new ResourceNotFoundException("Recharge transaction not found: " + transactionId));

        if ("SUCCESS".equals(txn.getStatus())) {
            return toResponse(txn);
        }

        if (success) {
            txn.setStatus("SUCCESS");
            txn.setPaymentReference(paymentReference != null && !paymentReference.isBlank() ? paymentReference : "PAY-" + transactionId);
            txn.setOperatorReference("OP-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase());
            txn.setVerifiedAt(LocalDateTime.now());
            txn.setFailureReason(null);
        } else {
            txn.setStatus("FAILED");
            txn.setPaymentReference(paymentReference);
            txn.setFailureReason("Payment verification declined or cancelled");
        }
        txn = rechargeRepository.save(txn);
        return toResponse(txn);
    }

    @Transactional(readOnly = true)
    public RechargeResponse getTransactionStatus(AppUser user, String transactionId) {
        RechargeTransaction txn = rechargeRepository.findByTransactionIdAndUserId(transactionId, user.getId())
            .orElseThrow(() -> new ResourceNotFoundException("Recharge transaction not found: " + transactionId));
        return toResponse(txn);
    }

    @Transactional(readOnly = true)
    public List<RechargeResponse> getHistory(AppUser user) {
        return rechargeRepository.findByUserIdOrderByCreatedAtDesc(user.getId())
            .stream()
            .map(this::toResponse)
            .toList();
    }

    private RechargeResponse toResponse(RechargeTransaction txn) {
        double amount = txn.getAmount() != null ? txn.getAmount().doubleValue() : 0.0;
        String pa = "recharge@manapay";
        String pn = "Mana+Pay+Recharge";
        String upiUrl = String.format(
            "upi://pay?pa=%s&pn=%s&am=%.2f&cu=INR&tr=%s&tn=Mobile+Recharge",
            pa, pn, amount, txn.getTransactionId());
        String phonePeUrl = String.format(
            "phonepe://pay?pa=%s&pn=%s&am=%.2f&cu=INR&tr=%s",
            pa, pn, amount, txn.getTransactionId());

        return RechargeResponse.builder()
            .transactionId(txn.getTransactionId())
            .status(txn.getStatus())
            .upiIntentUrl(upiUrl)
            .phonePeUrl(phonePeUrl)
            .amount(amount)
            .mobileNumber(txn.getMobileNumber())
            .operatorId(txn.getOperatorId())
            .planDescription(txn.getPlanDescription())
            .paymentReference(txn.getPaymentReference())
            .operatorReference(txn.getOperatorReference())
            .createdAt(txn.getCreatedAt() != null ? txn.getCreatedAt().toString() : null)
            .build();
    }
}
