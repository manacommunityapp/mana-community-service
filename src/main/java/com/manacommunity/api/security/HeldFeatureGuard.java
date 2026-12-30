package com.manacommunity.api.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

import java.util.List;

/**
 * Features that are built but wait for a sign-off (legal, bank or operations). Each stays off until its
 * setting is switched on, whatever role the caller has. Records made earlier can still be read, and a
 * bank mandate can still be cancelled.
 */
public class HeldFeatureGuard implements HandlerInterceptor {

    /** Rotating savings groups: rounds, contributions, payouts and their reminders. */
    public static final String KITTY_LEDGER = "app.launch.kitty-ledger-enabled";
    /** Standing permission to take money from a bank account. */
    public static final String BANK_MANDATES = "app.launch.bank-mandates-enabled";
    /** Opening Fresh in another city. */
    public static final String FRESH_NEW_CITY = "app.launch.fresh-new-city-enabled";

    /** @param method the only method held, or null for every one that changes something */
    record Held(String setting, String method, String path, boolean andBelow, String message) {
        boolean covers(String asked, String pattern) {
            return (method == null || method.equals(asked))
                    && (pattern.equals(path) || (andBelow && pattern.startsWith(path + "/")));
        }
    }

    private static final String KITTY_MESSAGE = "Kitty savings rounds are not available yet.";
    private static final String MANDATE_MESSAGE = "Automatic bank payments are not available yet.";

    static final List<Held> HELD = List.of(
            new Held(KITTY_LEDGER, null, "/api/v1/kitty-ledger/circles/{circleId}/cycles", false, KITTY_MESSAGE),
            new Held(KITTY_LEDGER, null, "/api/v1/kitty-ledger/cycles", true, KITTY_MESSAGE),
            new Held(KITTY_LEDGER, null, "/api/v1/kitty-ledger/contributions", true, KITTY_MESSAGE),
            new Held(KITTY_LEDGER, null, "/api/v1/kitty-ledger/scheduler", true, KITTY_MESSAGE),
            new Held(BANK_MANDATES, "POST", "/api/payments/auto-debit/mandate", false, MANDATE_MESSAGE),
            new Held(BANK_MANDATES, "POST", "/api/payments/mandates", false, MANDATE_MESSAGE),
            new Held(FRESH_NEW_CITY, "POST", "/api/v1/fresh/cities/launch", false,
                    "Opening Fresh in a new city is not available yet."));

    private final Environment settings;

    public HeldFeatureGuard(Environment settings) {
        this.settings = settings;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String method = request.getMethod();
        if ("GET".equals(method) || "HEAD".equals(method) || "OPTIONS".equals(method)) {
            return true;
        }
        Object pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        if (pattern == null) {
            return true;
        }
        for (Held held : HELD) {
            if (held.covers(method, pattern.toString())
                    && !settings.getProperty(held.setting(), Boolean.class, false)) {
                throw new ResponseStatusException(HttpStatus.NOT_IMPLEMENTED, held.message());
            }
        }
        return true;
    }
}
