package com.manacommunity.api.rbac.review;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * @param current     the open review, if there is one
 * @param past        the last ten that are finished, newest first
 * @param everyMonths how often a review starts by itself; null when it does not
 * @param nextOn      the day the next one starts by itself
 */
public record AccessReviewOverview(Summary current, List<Summary> past, Integer everyMonths, LocalDate nextOn) {

    /**
     * @param startedBy null when the schedule started it, or the account is gone
     * @param open      still to decide; in a finished review, those nobody decided, which stayed as they were
     */
    public record Summary(Long id, LocalDateTime startedAt, String startedBy, LocalDate dueOn, LocalDateTime finishedAt,
                          String finishedBy, int kept, int removed, int open) {
    }
}
