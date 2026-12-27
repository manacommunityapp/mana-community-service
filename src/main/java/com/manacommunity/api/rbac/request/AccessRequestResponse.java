package com.manacommunity.api.rbac.request;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * @param until                 the last day it is wanted, or was given, for; null means without an end date
 * @param personName            null when the account is gone
 * @param currentRoles          what the person holds now; empty in the person's own list
 * @param replacesOwnPermissions approving without an end date clears permissions given to this person individually, as any
 *                              change to their permanent roles does
 */
public record AccessRequestResponse(Long id, String role, String reason, AccessRequest.Status status, LocalDate until,
                                    LocalDateTime askedAt,
                                    Long personId, String personName, List<String> currentRoles,
                                    boolean replacesOwnPermissions, String decidedBy, LocalDateTime decidedAt,
                                    String decisionNote) {
}
