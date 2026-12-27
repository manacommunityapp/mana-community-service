package com.manacommunity.api.rbac.request;

import java.time.LocalDateTime;
import java.util.List;

/**
 * @param personName            null when the account is gone
 * @param currentRoles          what the person holds now; empty in the person's own list
 * @param replacesOwnPermissions approving clears permissions given to this person individually, as any role change does
 */
public record AccessRequestResponse(Long id, String role, String reason, AccessRequest.Status status, LocalDateTime askedAt,
                                    Long personId, String personName, List<String> currentRoles,
                                    boolean replacesOwnPermissions, String decidedBy, LocalDateTime decidedAt,
                                    String decisionNote) {
}
