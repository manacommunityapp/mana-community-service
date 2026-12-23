package com.manacommunity.api.fresh.subscription.scheduler;

import com.manacommunity.api.common.lock.DistributedJobLockService;
import com.manacommunity.api.fresh.subscription.service.FreshSubscriptionSchedulerService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 05:00 IST: charges Mana Fresh subscriptions and creates the day's orders. Only one server runs it
 * (cluster lease), like the daily-basket jobs; each subscription is also row-locked while it is charged.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FreshSubscriptionScheduler {

    private final FreshSubscriptionSchedulerService schedulerService;
    private final DistributedJobLockService jobLockService;

    @Scheduled(cron = "0 0 5 * * *", zone = "Asia/Kolkata")
    public void runDailySubscriptionOrders() {
        jobLockService.executeWithLock("fresh_subscription_daily_orders", Duration.ofMinutes(30), () -> {
            try {
                schedulerService.generateDailyOrders();
            } catch (Exception e) {
                log.error("Fresh subscription daily run failed: {}", e.getMessage(), e);
            }
        });
    }
}
