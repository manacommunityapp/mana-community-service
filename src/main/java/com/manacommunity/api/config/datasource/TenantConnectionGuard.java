package com.manacommunity.api.config.datasource;

import com.zaxxer.hikari.HikariDataSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Tracks in-flight HTTP requests per community tenant.
 * If a single tenant holds more than 30% of the HikariCP max-pool-size,
 * new requests from that tenant are rejected with a 503 before any DB
 * connection is acquired — keeping the pool available for other tenants.
 */
@Component
public class TenantConnectionGuard {

    private static final double TENANT_POOL_THRESHOLD = 0.30;

    private final ConcurrentHashMap<Long, AtomicInteger> inflightPerTenant = new ConcurrentHashMap<>();

    @Autowired(required = false)
    private HikariDataSource primaryDataSource;

    public boolean tryAcquire(Long communityId) {
        if (communityId == null) return true;
        int poolMax = getPoolMax();
        int tenantMax = (int) Math.ceil(poolMax * TENANT_POOL_THRESHOLD);

        AtomicInteger counter = inflightPerTenant.computeIfAbsent(communityId, k -> new AtomicInteger(0));
        int current = counter.get();
        if (current >= tenantMax) {
            return false;
        }
        counter.incrementAndGet();
        return true;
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
