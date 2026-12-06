package com.manacommunity.api.visitor.guestpass;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.LocalDate;

/** The six-digit entry code of a recurring invite; it is new every day and follows from the pass's own seed. */
final class DailyCode {

    private DailyCode() {
    }

    static String of(String seed, LocalDate day) {
        if (seed == null || seed.isBlank()) {
            throw new IllegalArgumentException("A recurring invite needs a seed");
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(seed.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] digest = mac.doFinal(day.toString().getBytes(StandardCharsets.UTF_8));
            long value = ((digest[0] & 0x7fL) << 24) | ((digest[1] & 0xffL) << 16) | ((digest[2] & 0xffL) << 8) | (digest[3] & 0xffL);
            return String.format("%06d", value % 1_000_000L);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA256 is unavailable", e);
        }
    }
}
