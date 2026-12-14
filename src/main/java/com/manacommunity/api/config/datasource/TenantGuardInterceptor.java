package com.manacommunity.api.config.datasource;

import com.manacommunity.api.config.tenant.TenantContext;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

@Slf4j
@Component
@RequiredArgsConstructor
public class TenantGuardInterceptor implements HandlerInterceptor {

    private static final String ATTR_COMMUNITY = "guardCommunityId";

    @Value("${mana.tenant.guard.acquire-timeout-ms:4000}")
    private long acquireTimeoutMs;

    private final TenantConnectionGuard guard;

    /**
     * Session bootstrap calls. They are cheap, and when a community is busy they must still get through:
     * a user who cannot log in cannot do anything, so these never wait behind (or count against) the
     * community's request allowance.
     */
    static boolean isSessionBootstrap(HttpServletRequest request) {
        String uri = request.getRequestURI();
        if (uri == null) return false;
        String context = request.getContextPath();
        if (context != null && !context.isEmpty() && uri.startsWith(context)) {
            uri = uri.substring(context.length());
        }
        // Anything odd about the path is treated as an ordinary request, never as an exempt one.
        if (uri.contains("..") || uri.contains(";") || uri.contains("//")) return false;
        return uri.startsWith("/api/auth/")
                || uri.equals("/api/users/me")
                || uri.equals("/api/profile");
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        // An async or error dispatch of a request that is already counted must not take a second slot.
        if (request.getDispatcherType() != DispatcherType.REQUEST) return true;
        if (isSessionBootstrap(request)) return true;

        Long communityId = TenantContext.getCommunityId();
        if (communityId == null) return true;

        if (!guard.tryAcquire(communityId, acquireTimeoutMs)) {
            log.warn("Tenant connection limit reached: community={} inflight={} uri={}",
                    communityId, guard.getInflight(communityId), request.getRequestURI());
            response.setStatus(HttpStatus.SERVICE_UNAVAILABLE.value());
            response.setHeader("Retry-After", "1");
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("{\"error\":\"Service busy: too many concurrent requests from this community\"}");
            return false;
        }
        request.setAttribute(ATTR_COMMUNITY, communityId);
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        Long communityId = (Long) request.getAttribute(ATTR_COMMUNITY);
        if (communityId != null) {
            // Release once: clearing the attribute stops a later completion from freeing someone else's slot.
            request.removeAttribute(ATTR_COMMUNITY);
            guard.release(communityId);
        }
    }
}
