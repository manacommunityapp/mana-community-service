package com.manacommunity.api.rbac.temporary;

import java.time.LocalDate;

/**
 * @param personName null in the person's own list, and when the account is gone
 * @param from       the first day it applies
 * @param until      the last day it applies
 * @param started    false while the first day is still to come
 * @param replacesOwnPermissions making it permanent clears permissions given to this person individually
 */
public record TemporaryRoleResponse(Long id, Long personId, String personName, String role, LocalDate from, LocalDate until,
                                    boolean started, boolean replacesOwnPermissions, String givenBy) {
}
