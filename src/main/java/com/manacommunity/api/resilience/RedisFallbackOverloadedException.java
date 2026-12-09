package com.manacommunity.api.resilience;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

/**
 * Thrown when Redis is unavailable (or cold-miss bursts occur) and the per-node
 * database fallback rate limiter rejects excess requests to protect PostgreSQL
 * and the HikariCP connection pool from a Cache Stampede.
 */
@ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
public class RedisFallbackOverloadedException extends RuntimeException {

    public RedisFallbackOverloadedException(String message) {
        super(message);
    }
}
