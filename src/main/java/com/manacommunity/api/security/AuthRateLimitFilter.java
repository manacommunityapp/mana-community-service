package com.manacommunity.api.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.platform.ratelimit.DistributedRateLimitService;
import com.manacommunity.platform.ratelimit.DistributedRateLimitService.RateLimitResult;
import com.manacommunity.platform.ratelimit.RateLimitType;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.SequenceInputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Locale;

/**
 * Strict per-endpoint rate limiter for authentication endpoints.
 * Uses {@link DistributedRateLimitService} (Redis-backed) so counters are
 * consistent across multiple application instances. Falls back to in-memory
 * when Redis is unavailable — limits are still enforced, never skipped.
 */
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
public class AuthRateLimitFilter extends OncePerRequestFilter {

    private static final int MAX_INSPECTED_BODY = 16 * 1024;
    /** The longest an email address can be. The key is caller-supplied and is stored. */
    private static final int MAX_ACCOUNT_KEY = 254;
    private static final ObjectMapper JSON = new ObjectMapper();

    private final boolean enabled;
    private final boolean bypassLocalhost;
    private final boolean trustForwardedHeader;
    private final DistributedRateLimitService rateLimitService;

    public AuthRateLimitFilter(
            @Value("${app.security.auth-rate-limit.enabled:${app.security.rate-limit.enabled:true}}") boolean enabled,
            @Value("${app.security.auth-rate-limit.bypass-localhost:true}") boolean bypassLocalhost,
            @Value("${app.security.rate-limit.trust-forwarded-header:false}") boolean trustForwardedHeader,
            @Autowired(required = false) DistributedRateLimitService rateLimitService) {
        this.enabled = enabled;
        this.bypassLocalhost = bypassLocalhost;
        this.trustForwardedHeader = trustForwardedHeader;
        this.rateLimitService = rateLimitService;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        if (!enabled || rateLimitService == null || !"POST".equalsIgnoreCase(request.getMethod())) {
            chain.doFilter(request, response);
            return;
        }

        String uri = request.getRequestURI();
        RateLimitType type = resolveType(uri);
        if (type == null) {
            chain.doFilter(request, response);
            return;
        }

        String clientIp = ClientAddress.of(request, trustForwardedHeader);
        if (bypassLocalhost && isLoopback(clientIp)) {
            chain.doFilter(request, response);
            return;
        }

        // Login and registration post JSON, so the account has to be read from the body and the body replayed.
        byte[] body = new byte[0];
        if (isJson(request)) {
            InputStream original = request.getInputStream();
            body = original.readNBytes(MAX_INSPECTED_BODY);
            request = new ReplayableRequest(request, body, original);
        }
        String accountKey = resolveAccountKey(request, body, clientIp);
        RateLimitResult result = rateLimitService.check(clientIp, accountKey, type);

        if (!result.allowed()) {
            long retryAfter = result.resetAtEpochSecond() - System.currentTimeMillis() / 1000;
            long backoff = Math.max(1, retryAfter);
            writeTooManyRequests(request, response, backoff, type.name().toLowerCase());
            log.warn("Auth rate limit hit: endpoint={} ip={} remaining={}", type, clientIp, result.remaining());
            return;
        }

        chain.doFilter(request, response);
    }

    private RateLimitType resolveType(String uri) {
        if (uri.equals("/api/auth/login")) return RateLimitType.LOGIN;
        if (uri.equals("/api/auth/register")) return RateLimitType.REGISTRATION;
        if (uri.equals("/api/auth/forgot-password")) return RateLimitType.PASSWORD_RESET;
        if (uri.equals("/api/auth/send-signup-otp") || uri.equals("/api/auth/verify-signup-otp")
                || uri.startsWith("/api/otp/")) return RateLimitType.OTP;
        return null;
    }

    private boolean isJson(HttpServletRequest request) {
        String type = request.getContentType();
        return type != null && type.toLowerCase(Locale.ROOT).contains("json");
    }

    private String resolveAccountKey(HttpServletRequest request, byte[] body, String fallbackIp) {
        String account = accountFromBody(body);
        if (account == null) {
            account = request.getParameter("email");
        }
        if (account == null || account.isBlank()) {
            return fallbackIp;
        }
        String key = account.toLowerCase(Locale.ROOT).trim();
        return key.length() > MAX_ACCOUNT_KEY ? key.substring(0, MAX_ACCOUNT_KEY) : key;
    }

    /** {@code identifier} is what login posts (an email or a phone); the others post {@code email} or {@code phone}. */
    private String accountFromBody(byte[] body) {
        if (body.length == 0) return null;
        try {
            JsonNode json = JSON.readTree(body);
            for (String field : new String[]{"identifier", "email", "phone"}) {
                JsonNode value = json.get(field);
                if (value != null && value.isTextual() && !value.asText().isBlank()) {
                    return value.asText();
                }
            }
        } catch (IOException e) {
            log.debug("Could not read an account from the request body: {}", e.getMessage());
        }
        return null;
    }

    /** The request with the bytes already read put back in front of the rest of its body. */
    private static final class ReplayableRequest extends HttpServletRequestWrapper {
        private final ServletInputStream stream;

        ReplayableRequest(HttpServletRequest request, byte[] read, InputStream rest) {
            super(request);
            InputStream all = new SequenceInputStream(new ByteArrayInputStream(read), rest);
            this.stream = new ServletInputStream() {
                private boolean finished;

                @Override
                public int read() throws IOException {
                    int next = all.read();
                    finished = next < 0;
                    return next;
                }

                @Override
                public int read(byte[] into, int offset, int length) throws IOException {
                    int count = all.read(into, offset, length);
                    finished = count < 0;
                    return count;
                }

                @Override
                public boolean isFinished() {
                    return finished;
                }

                @Override
                public boolean isReady() {
                    return true;
                }

                @Override
                public void setReadListener(ReadListener listener) {
                    throw new UnsupportedOperationException("Asynchronous reads are not used on sign-in endpoints");
                }
            };
        }

        @Override
        public ServletInputStream getInputStream() {
            return stream;
        }

        @Override
        public BufferedReader getReader() throws IOException {
            String encoding = getCharacterEncoding();
            return new BufferedReader(new InputStreamReader(stream,
                    encoding != null ? encoding : StandardCharsets.UTF_8.name()));
        }
    }

    private boolean isLoopback(String ip) {
        if (ip == null || ip.isBlank()) return false;
        String trimmed = ip.trim();
        return "127.0.0.1".equals(trimmed) || "0:0:0:0:0:0:0:1".equals(trimmed)
                || "::1".equals(trimmed) || "localhost".equalsIgnoreCase(trimmed);
    }

    private void writeTooManyRequests(HttpServletRequest request, HttpServletResponse response,
                                      long retryAfterSeconds, String endpoint) throws IOException {
        response.setStatus(429);
        response.setContentType("application/json");
        response.setHeader("Retry-After", String.valueOf(retryAfterSeconds));
        String safePath = request.getRequestURI()
                .replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\r", "").replace("\n", "");
        response.getWriter().write("{"
                + "\"timestamp\":\"" + LocalDateTime.now() + "\","
                + "\"status\":429,"
                + "\"error\":\"RATE_LIMIT_EXCEEDED\","
                + "\"message\":\"Too many " + endpoint + " attempts. Please try again after "
                + retryAfterSeconds + " seconds.\","
                + "\"retryAfterSeconds\":" + retryAfterSeconds + ","
                + "\"type\":\"" + endpoint.toUpperCase() + "\","
                + "\"path\":\"" + safePath + "\"}");
    }
}
