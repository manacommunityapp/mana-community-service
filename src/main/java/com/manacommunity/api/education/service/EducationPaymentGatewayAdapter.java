package com.manacommunity.api.education.service;

import com.manacommunity.api.finance.wallet.service.CommunityWalletService;
import com.manacommunity.api.payments.config.CashfreeProperties;
import com.manacommunity.api.payments.config.RazorpayProperties;
import com.manacommunity.api.payments.config.dto.CheckoutOptionsResponse;
import com.manacommunity.api.payments.config.service.PaymentConfigService;
import com.razorpay.Order;
import com.razorpay.RazorpayClient;
import com.razorpay.RazorpayException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.json.JSONArray;
import org.json.JSONObject;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.*;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.*;

/**
 * Shared Education Fee Payment Gateway Adapter.
 * Aligns Web, Mobile, and Backend on CASHFREE as the primary platform gateway
 * (matching react-native-cashfree-pg-sdk & PaymentConfigService) while preserving
 * full RAZORPAY compatibility via a single unified interface.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class EducationPaymentGatewayAdapter {
    public static final String PROVIDER_CASHFREE = "CASHFREE";
    public static final String PROVIDER_RAZORPAY = "RAZORPAY";

    private final CommunityWalletService walletService;
    private final RazorpayProperties razorpayProperties;

    @Autowired(required = false)
    private CashfreeProperties cashfreeProperties;

    @Autowired(required = false)
    @Qualifier("cashfreeRestTemplate")
    private RestTemplate cashfreeRestTemplate;

    @Autowired(required = false)
    private RazorpayClient razorpayClient;

    @Autowired(required = false)
    private PaymentConfigService paymentConfigService;

    public record GatewayOrderResult(
            String provider,
            String gatewayOrderId,
            String paymentSessionId,
            String gatewayKeyId,
            String environment
    ) {}

    /** Resolves enabled gateways and primary default gateway for a community's education checkout UI. */
    public Map<String, Object> resolveCheckoutOptions(long communityId) {
        List<String> onlineGateways = new ArrayList<>();
        String defaultGateway = PROVIDER_CASHFREE;
        boolean manualEnabled = true;
        List<String> manualModes = List.of("UPI", "BANK_TRANSFER", "CASH", "CHEQUE");
        String instructions = null;

        if (paymentConfigService != null) {
            try {
                CheckoutOptionsResponse opts = paymentConfigService.getCheckoutOptions(communityId);
                if (opts != null) {
                    if (opts.getGatewayOptions() != null) {
                        for (String g : opts.getGatewayOptions()) {
                            String upper = g.toUpperCase(Locale.ROOT);
                            if ((PROVIDER_CASHFREE.equals(upper) || PROVIDER_RAZORPAY.equals(upper)) && !onlineGateways.contains(upper)) {
                                onlineGateways.add(upper);
                            }
                        }
                    }
                    if (opts.getDefaultGateway() != null && !opts.getDefaultGateway().isBlank()) {
                        defaultGateway = opts.getDefaultGateway().toUpperCase(Locale.ROOT);
                    }
                    manualEnabled = opts.isManualPaymentEnabled();
                    if (opts.getManualPaymentModes() != null && !opts.getManualPaymentModes().isEmpty()) {
                        manualModes = opts.getManualPaymentModes();
                    }
                    instructions = opts.getPaymentInstructions();
                }
            } catch (Exception ex) {
                log.debug("PaymentConfigService unavailable for community {}: {}", communityId, ex.getMessage());
            }
        }

        if (onlineGateways.isEmpty()) {
            if (isCashfreeConfigured()) onlineGateways.add(PROVIDER_CASHFREE);
            if (isRazorpayConfigured()) onlineGateways.add(PROVIDER_RAZORPAY);
        }
        if (onlineGateways.isEmpty()) {
            // Expose CASHFREE as primary platform choice even when PG keys are not yet provisioned locally
            onlineGateways.add(PROVIDER_CASHFREE);
        }
        if (!onlineGateways.contains(defaultGateway)) {
            defaultGateway = onlineGateways.contains(PROVIDER_CASHFREE) ? PROVIDER_CASHFREE : onlineGateways.get(0);
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("primaryGateway", defaultGateway);
        out.put("gatewayOptions", onlineGateways);
        out.put("cashfreeConfigured", isCashfreeConfigured());
        out.put("razorpayConfigured", isRazorpayConfigured());
        out.put("manualPaymentEnabled", manualEnabled);
        out.put("manualPaymentModes", manualModes);
        if (instructions != null) out.put("paymentInstructions", instructions);
        return out;
    }

    public String selectProvider(long communityId, String requestedProvider) {
        if (requestedProvider != null && !requestedProvider.isBlank()) {
            String upper = requestedProvider.trim().toUpperCase(Locale.ROOT);
            if (!Set.of(PROVIDER_CASHFREE, PROVIDER_RAZORPAY).contains(upper)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "gatewayProvider must be CASHFREE or RAZORPAY");
            }
            return upper;
        }
        Object primary = resolveCheckoutOptions(communityId).get("primaryGateway");
        String candidate = primary == null ? PROVIDER_CASHFREE : primary.toString().toUpperCase(Locale.ROOT);
        if (PROVIDER_CASHFREE.equals(candidate) && isCashfreeConfigured()) return PROVIDER_CASHFREE;
        if (PROVIDER_RAZORPAY.equals(candidate) && isRazorpayConfigured()) return PROVIDER_RAZORPAY;
        if (isCashfreeConfigured()) return PROVIDER_CASHFREE;
        if (isRazorpayConfigured()) return PROVIDER_RAZORPAY;
        return candidate;
    }

    public GatewayOrderResult createOrder(
            long communityId,
            long institutionId,
            long feeInvoiceId,
            long payerUserId,
            String payerEmail,
            String payerPhone,
            BigDecimal amount,
            String requestedProvider
    ) {
        String provider = selectProvider(communityId, requestedProvider);
        if (PROVIDER_CASHFREE.equals(provider)) {
            return createCashfreeOrder(communityId, institutionId, feeInvoiceId, payerUserId, payerEmail, payerPhone, amount);
        }
        return createRazorpayOrder(communityId, institutionId, feeInvoiceId, amount);
    }

    /** Verifies payment server-side against Cashfree REST API or Razorpay HMAC signature. */
    public String verifyGatewayPayment(String provider, String gatewayOrderId, String gatewayPaymentId, String gatewaySignature) {
        String effective = provider == null || provider.isBlank() ? PROVIDER_RAZORPAY : provider.toUpperCase(Locale.ROOT);
        if (PROVIDER_CASHFREE.equals(effective)) {
            return verifyCashfreeOrderPaid(gatewayOrderId, gatewayPaymentId);
        }
        if (gatewayPaymentId == null || gatewayPaymentId.isBlank() || gatewaySignature == null || gatewaySignature.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "gatewayPaymentId and gatewaySignature are required for Razorpay verification");
        }
        walletService.requireVerifiedGatewaySignature(gatewayOrderId, gatewayPaymentId, gatewaySignature);
        return gatewayPaymentId;
    }

    private GatewayOrderResult createCashfreeOrder(
            long communityId,
            long institutionId,
            long feeInvoiceId,
            long payerUserId,
            String payerEmail,
            String payerPhone,
            BigDecimal amount
    ) {
        if (!isCashfreeConfigured()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Cashfree payment gateway is not configured");
        }
        String orderId = "EDU_" + institutionId + "_" + feeInvoiceId + "_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase(Locale.ROOT);
        JSONObject payload = new JSONObject()
                .put("order_id", orderId)
                .put("order_amount", amount)
                .put("order_currency", cashfreeProperties.getCurrency())
                .put("order_note", "Mana Education Fee Invoice #" + feeInvoiceId)
                .put("customer_details", new JSONObject()
                        .put("customer_id", "edu_u_" + payerUserId)
                        .put("customer_email", payerEmail != null && !payerEmail.isBlank() ? payerEmail : "parent@manacommunity.app")
                        .put("customer_phone", payerPhone != null && !payerPhone.isBlank() ? payerPhone : "9999999999"))
                .put("order_tags", new JSONObject()
                        .put("purpose", "EDUCATION_FEE")
                        .put("community_id", String.valueOf(communityId))
                        .put("institution_id", String.valueOf(institutionId))
                        .put("fee_invoice_id", String.valueOf(feeInvoiceId)));
        try {
            ResponseEntity<String> resp = cashfreeRestTemplate.exchange(
                    cashfreeProperties.getBaseUrl() + "/orders",
                    HttpMethod.POST,
                    new HttpEntity<>(payload.toString(), cashfreeHeaders()),
                    String.class
            );
            JSONObject body = new JSONObject(Objects.requireNonNullElse(resp.getBody(), "{}"));
            String cfOrderId = body.optString("order_id", orderId);
            String sessionId = body.optString("payment_session_id", "");
            if (sessionId.isBlank()) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Cashfree did not return a payment_session_id");
            }
            String env = cashfreeProperties.getBaseUrl().contains("sandbox") ? "SANDBOX" : "PRODUCTION";
            return new GatewayOrderResult(PROVIDER_CASHFREE, cfOrderId, sessionId, null, env);
        } catch (ResponseStatusException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Cashfree order creation failed: " + ex.getMessage(), ex);
        }
    }

    private String verifyCashfreeOrderPaid(String orderId, String fallbackPaymentId) {
        if (!isCashfreeConfigured()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Cashfree payment gateway is not configured");
        }
        try {
            ResponseEntity<String> resp = cashfreeRestTemplate.exchange(
                    cashfreeProperties.getBaseUrl() + "/orders/" + orderId + "/payments",
                    HttpMethod.GET,
                    new HttpEntity<>(cashfreeHeaders()),
                    String.class
            );
            JSONArray payments = new JSONArray(Objects.requireNonNullElse(resp.getBody(), "[]"));
            for (int i = 0; i < payments.length(); i++) {
                JSONObject item = payments.getJSONObject(i);
                if ("SUCCESS".equalsIgnoreCase(item.optString("payment_status"))) {
                    return item.optString("cf_payment_id", fallbackPaymentId == null ? orderId : fallbackPaymentId);
                }
            }
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cashfree order " + orderId + " has no captured SUCCESS payment");
        } catch (ResponseStatusException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Cashfree verification failed: " + ex.getMessage(), ex);
        }
    }

    private GatewayOrderResult createRazorpayOrder(long communityId, long institutionId, long feeInvoiceId, BigDecimal amount) {
        if (!isRazorpayConfigured()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Razorpay payment gateway is unavailable");
        }
        long minor;
        try {
            minor = amount.movePointRight(2).longValueExact();
        } catch (ArithmeticException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Gateway amount must fit in two decimal places");
        }
        try {
            Order order = razorpayClient.orders.create(new JSONObject()
                    .put("amount", minor)
                    .put("currency", razorpayProperties.getCurrency())
                    .put("receipt", "edu_" + institutionId + "_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12))
                    .put("payment_capture", 1)
                    .put("notes", new JSONObject()
                            .put("purpose", "EDUCATION_FEE")
                            .put("institutionId", institutionId)
                            .put("feeInvoiceId", feeInvoiceId)
                            .put("communityId", communityId)));
            String reference = order.get("id");
            if (reference == null || reference.isBlank()) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Razorpay returned an invalid order");
            }
            return new GatewayOrderResult(PROVIDER_RAZORPAY, reference, null, razorpayProperties.getKeyId(), "LIVE");
        } catch (RazorpayException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Razorpay could not create an order", e);
        }
    }

    private HttpHeaders cashfreeHeaders() {
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_JSON);
        h.set("x-client-id", cashfreeProperties.getAppId());
        h.set("x-client-secret", cashfreeProperties.getSecretKey());
        h.set("x-api-version", cashfreeProperties.getApiVersion());
        return h;
    }

    public boolean isCashfreeConfigured() {
        return cashfreeProperties != null
                && cashfreeProperties.isEnabled()
                && cashfreeProperties.getAppId() != null && !cashfreeProperties.getAppId().isBlank()
                && cashfreeProperties.getSecretKey() != null && !cashfreeProperties.getSecretKey().isBlank()
                && cashfreeRestTemplate != null;
    }

    public boolean isRazorpayConfigured() {
        return walletService != null && walletService.isGatewayVerificationConfigured() && razorpayClient != null;
    }
}
