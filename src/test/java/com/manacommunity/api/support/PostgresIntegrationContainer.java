package com.manacommunity.api.support;

import org.testcontainers.containers.PostgreSQLContainer;

/**
 * Shared singleton PostgreSQL Testcontainer for all Failsafe integration tests.
 * Started once per JVM and kept alive across cached Spring contexts and @Nested classes;
 * Testcontainers Ryuk reaps the container on JVM shutdown.
 */
public final class PostgresIntegrationContainer {

    private static final PostgreSQLContainer<?> INSTANCE =
        new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("testdb")
            .withUsername("test")
            .withPassword("test");

    static {
        INSTANCE.start();
    }

    private PostgresIntegrationContainer() {
    }

    public static PostgreSQLContainer<?> getInstance() {
        return INSTANCE;
    }
}
