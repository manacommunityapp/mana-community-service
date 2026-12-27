package com.manacommunity.api.rbac.history;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * @param personName null for a change to a role itself, or when the account is gone
 * @param until      the last day of a role held until a date
 * @param changedBy  null when nobody was signed in, or when the account is gone
 */
public record RoleChangeResponse(Long id, RoleChange.Kind kind, String role, Long personId, String personName,
                                 List<String> added, List<String> removed, LocalDate until, String changedBy,
                                 LocalDateTime changedAt) {
}
