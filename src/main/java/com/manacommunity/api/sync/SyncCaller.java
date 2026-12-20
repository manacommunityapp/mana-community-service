package com.manacommunity.api.sync;

import com.manacommunity.api.rbac.service.ErpTenantGuard;
import com.manacommunity.api.sync.dto.SyncDtos.PullSyncRequest;
import com.manacommunity.api.sync.dto.SyncDtos.PushSyncBatchRequest;
import com.manacommunity.api.user.security.UserPrincipal;
import org.springframework.security.access.AccessDeniedException;

import java.util.Set;

/**
 * Ties a sync request to the signed-in user. The user and community in the body are
 * written by the client, so they must not decide who acted or which community is read.
 */
final class SyncCaller {

    private static final Set<String> GATE_AUTHORITIES =
            Set.of("Manage Gate", "ROLE_ADMIN", "ROLE_SUPER_ADMIN");

    private SyncCaller() {}

    static PushSyncBatchRequest bind(PushSyncBatchRequest request, UserPrincipal principal) {
        request.setUserId(ErpTenantGuard.requireUserId(principal));
        request.setCommunityId(ErpTenantGuard.resolveScopedCommunityId(principal, request.getCommunityId()));
        boolean hasGateActions = request.getMutations() != null
                && request.getMutations().stream().anyMatch(OfflineSyncServiceImpl::isGateMutation);
        if (hasGateActions && principal.getAuthorities().stream()
                .noneMatch(a -> GATE_AUTHORITIES.contains(a.getAuthority()))) {
            throw new AccessDeniedException("Only gate staff can record gate entries.");
        }
        return request;
    }

    static PullSyncRequest bind(PullSyncRequest request, UserPrincipal principal) {
        request.setUserId(ErpTenantGuard.requireUserId(principal));
        request.setCommunityId(ErpTenantGuard.resolveScopedCommunityId(principal, request.getCommunityId()));
        return request;
    }
}
