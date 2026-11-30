package com.manacommunity.api.config.datasource;

import com.manacommunity.api.config.tenant.TenantContext;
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

    @Value("${mana.tenant.guard.acquire-timeout-ms:500}")
    private long acquireTimeoutMs;

    private final TenantConnectionGuard guard;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        Long communityId = TenantContext.getCommunityId();
        if (communityId == null) return true;

        if (!guard.tryAcquire(communityId, acquireTimeoutMs)) {
            log.warn("Tenant connection limit reached: community={} inflight={}", communityId, guard.getInflight(communityId));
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
            guard.release(communityId);
        }
    }
}
