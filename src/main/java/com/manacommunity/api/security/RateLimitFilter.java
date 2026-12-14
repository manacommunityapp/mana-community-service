package com.manacommunity.api.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Lightweight, dependency-free per-client fixed-window rate limiter. Protects the
 * API from brute-force and basic denial-of-service by capping how many requests a
 * single client IP may make per minute. Runs before Spring Security so it also
 * shields unauthenticated endpoints (login/register).
 *
 * <p>Configurable via {@code app.security.rate-limit.*}. Tune the limit to your
 * traffic; the default is deliberately generous so normal UI usage is unaffected.</p>
 */
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RateLimitFilter extends OncePerRequestFilter {

    private static final long WINDOW_MS = 60_000L;
    /** Hard cap on tracked clients to bound memory (the limiter must not itself be a DoS vector). */
    private static final int MAX_TRACKED_CLIENTS = 50_000;

    private final boolean enabled;
    private final int limit;
    private final boolean trustForwardedHeader;

    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();
    private final ReentrantLock eviction = new ReentrantLock();
    private final int maxTrackedClients;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private JwtTokenProvider tokens;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private CookieAuthHelper cookies;

    @org.springframework.beans.factory.annotation.Autowired
    public RateLimitFilter(
            @Value("${app.security.rate-limit.enabled:true}") boolean enabled,
            @Value("${app.security.rate-limit.requests-per-minute:300}") int requestsPerMinute,
            @Value("${app.security.rate-limit.trust-forwarded-header:false}") boolean trustForwardedHeader) {
        this(enabled, requestsPerMinute, trustForwardedHeader, MAX_TRACKED_CLIENTS);
    }

    RateLimitFilter(boolean enabled, int requestsPerMinute, boolean trustForwardedHeader, int maxTrackedClients) {
        this.maxTrackedClients = maxTrackedClients;
        this.enabled = enabled;
        this.limit = requestsPerMinute;
        this.trustForwardedHeader = trustForwardedHeader;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        // Only meter API traffic; let static assets / swagger through untouched.
        if (!enabled || !request.getRequestURI().startsWith("/api/")) {
            chain.doFilter(request, response);
            return;
        }

        String clientId = clientKey(request);
        long now = System.currentTimeMillis();

        if (windows.size() >= maxTrackedClients && !windows.containsKey(clientId)) {
            makeRoom(now);
        }

        Window window = windows.compute(clientId, (k, current) -> {
            if (current == null || now - current.start >= WINDOW_MS) {
                return new Window(now); // fresh window, count starts at 1
            }
            current.count.incrementAndGet();
            return current;
        });

        if (window.count.get() > limit) {
            long retryAfter = Math.max(1, (WINDOW_MS - (now - window.start)) / 1000);
            writeTooManyRequests(request, response, retryAfter);
            log.warn("Rate limit exceeded for {} on {}", clientId, request.getRequestURI());
            return;
        }

        chain.doFilter(request, response);
    }

    /**
     * A signed-in person is counted on their own, so a society sharing one Wi-Fi address does not
     * share one allowance. Only a token this server signed counts, so it cannot be made up.
     */
    private String clientKey(HttpServletRequest request) {
        if (tokens != null && cookies != null) {
            try {
                String token = cookies.extractAccessToken(request);
                String header = request.getHeader("Authorization");
                if (token == null && header != null && header.startsWith("Bearer ")) {
                    token = header.substring(7).trim();
                }
                if (token != null && tokens.validateToken(token) && tokens.isAccessToken(token)) {
                    Long userId = tokens.getUserId(token);
                    if (userId != null) return "user:" + userId;
                }
            } catch (RuntimeException unreadable) {
                // Counted against the address instead.
            }
        }
        return ClientAddress.of(request, trustForwardedHeader);
    }

    /**
     * Drops expired windows and, if the map is still full, a tenth of the rest. The quietest clients go first, so a
     * flood of made-up addresses pushes out its own one-request entries rather than the clients being held back.
     */
    private void makeRoom(long now) {
        if (!eviction.tryLock()) {
            return;
        }
        try {
            windows.entrySet().removeIf(e -> now - e.getValue().start >= WINDOW_MS);
            int excess = windows.size() - (maxTrackedClients - Math.max(1, maxTrackedClients / 10));
            if (excess > 0) {
                // Counts are copied first: they change under us, which would break the sort.
                windows.entrySet().stream()
                        .map(e -> Map.entry(e.getKey(), e.getValue().count.get()))
                        .sorted(Map.Entry.comparingByValue())
                        .limit(excess)
                        .forEach(e -> windows.remove(e.getKey()));
            }
        } finally {
            eviction.unlock();
        }
    }

    int trackedClients() {
        return windows.size();
    }

    private void writeTooManyRequests(HttpServletRequest request, HttpServletResponse response,
                                      long retryAfterSeconds) throws IOException {
        response.setStatus(429); // 429 Too Many Requests
        response.setContentType("application/json");
        response.setHeader("Retry-After", String.valueOf(retryAfterSeconds));
        String safePath = request.getRequestURI()
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\r", "")
                .replace("\n", "");
        String body = "{"
                + "\"timestamp\":\"" + LocalDateTime.now() + "\","
                + "\"status\":429,"
                + "\"error\":\"RATE_LIMIT_EXCEEDED\","
                + "\"message\":\"Too many requests. Please slow down and retry shortly.\","
                + "\"path\":\"" + safePath + "\"}";
        response.getWriter().write(body);
    }

    private static final class Window {
        final long start;
        final AtomicInteger count;

        Window(long start) {
            this.start = start;
            this.count = new AtomicInteger(1);
        }
    }
}
