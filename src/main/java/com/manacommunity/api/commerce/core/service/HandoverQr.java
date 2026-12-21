package com.manacommunity.api.commerce.core.service;

import java.util.UUID;

/**
 * The code in an order's handover QR. It used to be "QR-MANA-" + the order
 * number, which a seller already knows, so a seller could complete an order
 * without the buyer. It is now random (122 bits) and shown only to the buyer.
 */
public final class HandoverQr {

    private HandoverQr() {
    }

    public static String newToken() {
        return "QR-" + UUID.randomUUID().toString().replace("-", "").toUpperCase(java.util.Locale.ROOT);
    }
}
