package com.manacommunity.api.finance.service;

import com.manacommunity.api.model.Invoice;
import com.manacommunity.api.payments.config.RazorpayProperties;
import com.manacommunity.api.payments.exception.PaymentGatewayException;
import com.razorpay.RazorpayClient;
import com.razorpay.RazorpayException;
import lombok.RequiredArgsConstructor;
import org.json.JSONObject;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

/** Raises the gateway order for a maintenance payment, so the amount is fixed on the gateway's side too. */
@Component
@RequiredArgsConstructor
public class MaintenanceGatewayOrders {

    private final ObjectProvider<RazorpayClient> client;
    private final RazorpayProperties properties;

    public String create(Invoice invoice, BigDecimal amount) {
        RazorpayClient razorpay = client.getIfAvailable();
        if (razorpay == null) {
            // No gateway configured: the id is only a local reference and can never be verified.
            return "order_mana_" + invoice.getId() + "_" + System.currentTimeMillis();
        }
        JSONObject request = new JSONObject();
        request.put("amount", amount.movePointRight(2).longValueExact());
        request.put("currency", properties.getCurrency() == null || properties.getCurrency().isBlank()
                ? "INR" : properties.getCurrency());
        request.put("receipt", "mnt_" + invoice.getId() + "_" + System.currentTimeMillis());
        request.put("payment_capture", 1);
        try {
            return razorpay.orders.create(request).get("id");
        } catch (RazorpayException e) {
            throw new PaymentGatewayException("Payment gateway error. Please try again.", e);
        }
    }
}
