package com.manacommunity.api.unit.config;

import com.manacommunity.api.config.datasource.TenantConnectionGuard;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@DisplayName("A community's requests never outnumber the database pool")
class TenantConnectionGuardPoolTest {

    private static int admitted(int poolSize, int minimum) {
        HikariDataSource pool = mock(HikariDataSource.class);
        when(pool.getMaximumPoolSize()).thenReturn(poolSize);
        TenantConnectionGuard guard = new TenantConnectionGuard();
        ReflectionTestUtils.setField(guard, "primaryDataSource", pool);
        ReflectionTestUtils.setField(guard, "minimumTenantConcurrentRequests", minimum);
        int count = 0;
        while (count < 500 && guard.tryAcquire(7L)) count++;
        return count;
    }

    @Test
    void aSmallPoolCapsTheConfiguredMinimum() {
        assertThat(admitted(25, 40)).isEqualTo(20);
    }

    @Test
    void aPoolWithRoomKeepsTheConfiguredMinimum() {
        assertThat(admitted(50, 40)).isEqualTo(40);
        assertThat(admitted(200, 40)).isEqualTo(60);
    }
}
