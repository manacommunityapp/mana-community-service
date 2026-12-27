package com.manacommunity.api.rbac.review;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.List;
import java.util.function.Consumer;

/** Starts the reviews that are due and reminds administrators of open ones, each morning. */
@Slf4j
@Component
@RequiredArgsConstructor
public class AccessReviewJob {

    private final AccessReviewRepository reviews;
    private final AccessReviewScheduleRepository schedules;
    private final AccessReviewService accessReviews;

    @Scheduled(cron = "0 30 9 * * *", zone = "Asia/Kolkata")
    public void run() {
        LocalDate today = LocalDate.now();
        each(schedules.findDue(today), accessReviews::startScheduled);
        each(reviews.findToRemind(today, today.plusDays(AccessReviewService.REMINDER_DAYS)), accessReviews::remind);
    }

    private static void each(List<Long> ids, Consumer<Long> action) {
        for (Long id : ids) {
            try {
                action.accept(id);
            } catch (RuntimeException e) {
                log.warn("Access review step for {} is left for the next run: {}", id, e.getMessage());
            }
        }
    }
}
