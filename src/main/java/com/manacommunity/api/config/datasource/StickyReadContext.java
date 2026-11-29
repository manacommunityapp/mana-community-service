package com.manacommunity.api.config.datasource;

public final class StickyReadContext {

    private static final ThreadLocal<Long> STICKY_UNTIL = new ThreadLocal<>();

    private static final long STICKY_DURATION_MS = 2_000;

    private StickyReadContext() {}

    public static void markWritten() {
        STICKY_UNTIL.set(System.currentTimeMillis() + STICKY_DURATION_MS);
    }

    public static boolean isPrimaryRequired() {
        Long until = STICKY_UNTIL.get();
        if (until == null) return false;
        if (System.currentTimeMillis() < until) return true;
        STICKY_UNTIL.remove();
        return false;
    }

    public static void clear() {
        STICKY_UNTIL.remove();
    }
}
