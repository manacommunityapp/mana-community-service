package com.manacommunity.api.rbac.presets;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.UriUtils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Holds the view-only admin and auditor roles to what they are for: any request that would change something is
 * refused, and so are downloads. It runs once the caller is known, ahead of every controller, so it covers every
 * endpoint rather than the few that remember to check.
 */
public class ReadOnlyRoleFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated()) {
            chain.doFilter(request, response);
            return;
        }
        Set<String> authorities = auth.getAuthorities().stream().map(GrantedAuthority::getAuthority).collect(Collectors.toSet());
        if (!ReadOnlyPolicy.isReadOnly(authorities)) {
            chain.doFilter(request, response);
            return;
        }
        String path = request.getRequestURI();
        String context = request.getContextPath();
        if (context != null && !context.isEmpty() && path.startsWith(context)) {
            path = path.substring(context.length());
        }
        // Match what the controller will see: percent-encoded letters and ";" parameters are not part of the name.
        path = UriUtils.decode(path.replaceAll(";[^/]*", ""), StandardCharsets.UTF_8);
        boolean auditor = authorities.contains("ROLE_" + ReadOnlyPolicy.AUDITOR) && !authorities.contains("ROLE_" + ReadOnlyPolicy.VIEW_ONLY_ADMIN);
        String format = "GET".equalsIgnoreCase(request.getMethod()) ? request.getParameter("format") : null;
        ReadOnlyPolicy.Verdict verdict = ReadOnlyPolicy.check(request.getMethod(), path, auditor, format);
        if (verdict.allowed()) {
            chain.doFilter(request, response);
            return;
        }
        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write("{\"status\":403,\"error\":\"Forbidden\",\"message\":\"" + verdict.reason() + "\"}");
    }
}
