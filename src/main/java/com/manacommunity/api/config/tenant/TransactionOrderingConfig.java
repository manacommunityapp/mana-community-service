package com.manacommunity.api.config.tenant;

import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.transaction.annotation.EnableTransactionManagement;

/**
 * Pins the transaction advisor just outside the unordered aspects, so that {@link HibernateTenantFilterAspect} always
 * runs on the transaction's own connection. Without an explicit order this depended on bean registration order.
 * Caching stays outside the transaction (see {@code CacheConfig}).
 */
@Configuration
@EnableTransactionManagement(order = Ordered.LOWEST_PRECEDENCE - 1, proxyTargetClass = true)
public class TransactionOrderingConfig {
}
