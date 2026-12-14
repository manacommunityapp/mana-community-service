package com.manacommunity.api.config.datasource;

import com.zaxxer.hikari.HikariDataSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.TimeUnit;

/**
 * Tracks in-flight HTTP requests per community tenant. Each tenant gets a
 * configurable minimum request allowance, scaled upward for larger database
 * pools, before additional requests are queued or rejected with a 503.
 */
@Component
public class TenantConnectionGuard {

    private static final double TENANT_POOL_THRESHOLD = 0.30;

    @Value("${mana.capacity.tenant-min-concurrent-requests:40}")
    private int minimumTenantConcurrentRequests;

    private final ConcurrentHashMap<Long, AtomicInteger> inflightPerTenant = new ConcurrentHashMap<>();

    @Autowired(required = false)
    private HikariDataSource primaryDataSource;

    public boolean tryAcquire(Long communityId) {
        return tryAcquire(communityId, 0);
    }

    /**
     * Acquires an in-flight request slot, briefly queueing bursts so ordinary
     * dashboard fan-out does not turn into transient 503 responses.
     */
    public boolean tryAcquire(Long communityId, long waitMillis) {
        if (communityId == null) return true;
        int poolMax = getPoolMax();
        int wanted = Math.max(minimumTenantConcurrentRequests,
                (int) Math.ceil(poolMax * TENANT_POOL_THRESHOLD));
        // Never let in more than the pool can serve at once, and keep some connections back for
        // signing in and background work. Requests beyond that only queue for a connection.
        int reserve = Math.max(2, poolMax / 5);
        int tenantMax = Math.min(wanted, Math.max(1, poolMax - reserve));

        AtomicInteger counter = inflightPerTenant.computeIfAbsent(communityId, k -> new AtomicInteger(0));
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(Math.max(0, waitMillis));
        while (true) {
            int current = counter.get();
            if (current < tenantMax && counter.compareAndSet(current, current + 1)) {
                return true;
            }
            if (waitMillis <= 0 || System.nanoTime() >= deadline) {
                return false;
            }
            try {
                TimeUnit.MILLISECONDS.sleep(Math.min(10, Math.max(1,
                        TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime()))));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
    }

    public void release(Long communityId) {
        if (communityId == null) return;
        AtomicInteger counter = inflightPerTenant.get(communityId);
        if (counter != null) {
            counter.updateAndGet(v -> Math.max(0, v - 1));
        }
    }

    public int getInflight(Long communityId) {
        AtomicInteger counter = inflightPerTenant.get(communityId);
        return counter == null ? 0 : counter.get();
    }

    private int getPoolMax() {
        if (primaryDataSource != null) {
            return primaryDataSource.getMaximumPoolSize();
        }
        return 15;
    }
}
