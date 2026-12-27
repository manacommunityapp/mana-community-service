package com.manacommunity.api.rbac.review;

import java.time.LocalDateTime;
import java.util.List;

/**
 * @param personName            null when the account is gone
 * @param role                  null for the permissions given to the person individually
 * @param permissions           what those permissions are; empty for a role
 * @param otherRoles            what else the person holds in the society for good
 * @param accountOff            the account is switched off
 * @param held                  false when it was lost in another way since the review started
 * @param mine                  about the reader, so another administrator has to decide it
 * @param replacesOwnPermissions removing this role also clears the permissions given to the person individually
 */
public record AccessReviewItemResponse(Long id, Long personId, String personName, String home, String role,
                                       List<String> permissions, List<String> otherRoles, boolean accountOff, boolean held,
                                       boolean mine, boolean replacesOwnPermissions, AccessReviewItem.Decision decision,
                                       String decidedBy, LocalDateTime decidedAt) {
}
