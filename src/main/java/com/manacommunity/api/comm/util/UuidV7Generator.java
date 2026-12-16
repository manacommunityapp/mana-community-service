package com.manacommunity.api.comm.util;

import java.security.SecureRandom;
import java.util.UUID;

/**
 * Thread-safe monotonic RFC 9562 UUIDv7 generator.
 * Encodes 48-bit Unix epoch milliseconds in the high bits followed by
 * a monotonic sequence counter and cryptographic randomness so IDs are
 * both globally unique and strictly time-sortable in B-tree indexes.
 */
public final class UuidV7Generator {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static long lastTimestampMs = -1L;
    private static int sequence = 0;

    private UuidV7Generator() {}

    public static synchronized UUID next() {
        long nowMs = System.currentTimeMillis();
        if (nowMs == lastTimestampMs) {
            sequence = (sequence + 1) & 0x0FFF;
            if (sequence == 0) {
                while (nowMs <= lastTimestampMs) {
                    nowMs = System.currentTimeMillis();
                }
            }
        } else {
            lastTimestampMs = nowMs;
            sequence = RANDOM.nextInt(0x0400);
        }

        // 48-bit timestamp | 4-bit version (7) | 12-bit monotonic rand_a
        long msb = ((nowMs & 0xFFFFFFFFFFFFL) << 16)
                | (0x7000L)
                | (sequence & 0x0FFFL);

        // 2-bit variant (10) | 62-bit rand_b
        long lsb = (RANDOM.nextLong() & 0x3FFFFFFFFFFFFFFFL) | 0x8000000000000000L;
        return new UUID(msb, lsb);
    }
}
