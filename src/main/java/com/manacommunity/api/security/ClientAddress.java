package com.manacommunity.api.security;

import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletRequestWrapper;
import jakarta.servlet.http.HttpServletRequest;

/**
 * The address the rate limiters meter a request by.
 *
 * <p>It is read from the request as the container received it. With {@code server.forward-headers-strategy=framework},
 * Spring's {@code ForwardedHeaderFilter} wraps the request, hides {@code X-Forwarded-For} and reports its
 * <em>first</em> entry as the remote address. A caller chooses that entry: a proxy only appends to the header.
 */
final class ClientAddress {

    private ClientAddress() {
    }

    static String of(HttpServletRequest request, boolean trustForwardedHeader) {
        ServletRequest current = request;
        while (current instanceof ServletRequestWrapper wrapper) {
            current = wrapper.getRequest();
        }
        HttpServletRequest received = (HttpServletRequest) current;
        if (trustForwardedHeader) {
            String forwarded = received.getHeader("X-Forwarded-For");
            if (forwarded != null && !forwarded.isBlank()) {
                // The rightmost entry is the one our own reverse proxy (Nginx/ALB) added.
                String[] parts = forwarded.split(",");
                for (int i = parts.length - 1; i >= 0; i--) {
                    String candidate = parts[i].trim();
                    if (!candidate.isEmpty() && candidate.length() <= 64
                            && candidate.chars().allMatch(c -> Character.isLetterOrDigit(c) || c == '.' || c == ':')) {
                        return candidate;
                    }
                }
            }
        }
        return received.getRemoteAddr();
    }
}
