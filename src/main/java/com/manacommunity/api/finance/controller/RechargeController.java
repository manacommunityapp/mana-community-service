package com.manacommunity.api.finance.controller;

import com.manacommunity.api.finance.service.RechargeService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Mobile Recharge controller backed by RechargeService and RechargeTransaction persistence.
 */
@Slf4j
@RestController
@Profile("!prod")
@RequiredArgsConstructor
@RequestMapping({"/api/v1/recharge", "/api/recharge"})
public class RechargeController {

    private final RechargeService rechargeService;
    private final LoggedInUserService loggedInUserService;

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class RechargePlanDto {
        private String id;
        private String operatorId;
        private String category;
        private Integer price;
        private String validity;
        private String data;
        private String calls;
        private String sms;
        private String description;
        private Boolean isBestSeller;
        private Boolean isRecommended;
    }

    @Data @NoArgsConstructor @AllArgsConstructor
    public static class RechargeInitiateRequest {
        @NotBlank
        @Pattern(regexp = "\\d{10}", message = "mobileNumber must be a 10 digit number")
        private String mobileNumber;
        @NotBlank
        private String operatorId;
        @NotBlank
        private String circle;
        @NotBlank
        private String planId;
        @NotNull @Positive
        private Double amount;
        @NotBlank
        @Pattern(regexp = "PREPAID|POSTPAID", message = "rechargeType must be PREPAID or POSTPAID")
        private String rechargeType;
    }

    @Data @NoArgsConstructor @AllArgsConstructor
    public static class RechargeVerifyRequest {
        @NotBlank
        private String transactionId;
        private String paymentReference;
        private Boolean success = Boolean.TRUE;

        public boolean isSuccess() {
            return success == null || Boolean.TRUE.equals(success);
        }
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class RechargeResponse {
        private String transactionId;
        private String status;
        private String upiIntentUrl;
        private String phonePeUrl;
        private Double amount;
        private String mobileNumber;
        private String operatorId;
        private String planDescription;
        private String paymentReference;
        private String operatorReference;
        private String createdAt;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class MobileOperatorDto {
        private String id;
        private String name;
        private String shortName;
        private String icon;
        private String logoColor;
        private List<String> circles;
    }

    @GetMapping("/operators")
    public ResponseEntity<List<MobileOperatorDto>> getOperators() {
        return ResponseEntity.ok(rechargeService.getOperators());
    }

    @GetMapping("/plans")
    public ResponseEntity<List<RechargePlanDto>> getPlans(
            @RequestParam(required = false) String operatorId,
            @RequestParam(required = false) String operator) {
        String resolvedOperator = operatorId != null ? operatorId : (operator != null ? operator : "JIO");
        return ResponseEntity.ok(rechargeService.getPlans(resolvedOperator));
    }

    @PostMapping("/initiate")
    public ResponseEntity<RechargeResponse> initiateRecharge(
            @Valid @RequestBody RechargeInitiateRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(rechargeService.initiateRecharge(user, request));
    }

    @PostMapping("/verify")
    public ResponseEntity<RechargeResponse> verifyRecharge(
            @Valid @RequestBody RechargeVerifyRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(rechargeService.verifyRechargePayment(
                user, request.getTransactionId(), request.getPaymentReference(), request.isSuccess()));
    }

    @GetMapping("/{transactionId}/status")
    public ResponseEntity<RechargeResponse> getStatus(
            @PathVariable String transactionId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(rechargeService.getTransactionStatus(user, transactionId));
    }

    @GetMapping("/history")
    public ResponseEntity<List<RechargeResponse>> getHistory(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(rechargeService.getHistory(user));
    }
}
