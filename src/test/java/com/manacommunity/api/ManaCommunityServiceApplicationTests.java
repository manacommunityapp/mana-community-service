package com.manacommunity.api;

import com.manacommunity.api.support.PostgresIntegrationContainer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Smoke test: verifies the full Spring context loads without errors.
 * Uses the singleton TestContainers PostgreSQL so the real datasource config is validated.
 * Tagged "integration" so it only runs with mvn failsafe:integration-test.
 */
@Tag("integration")
@SpringBootTest(properties = {
    "spring.flyway.enabled=false",
    "app.security.jwt.secret=dGVzdC1zZWNyZXQta2V5LWZvci1pbnRlZ3JhdGlvbi10ZXN0cy0xMjM0NTY3ODkw",
    "spring.jpa.hibernate.ddl-auto=update",
    "spring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect",
    "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.PostgreSQLDialect",
    "spring.sql.init.mode=always",
    "spring.sql.init.separator=;;",
    "spring.sql.init.schema-locations=classpath:sql/init-schema-pg.sql"
})
@DisplayName("Application Context Load")
class ManaCommunityServiceApplicationTests {

    @DynamicPropertySource
    static void overrideDataSource(DynamicPropertyRegistry registry) {
        var postgres = PostgresIntegrationContainer.getInstance();
        registry.add("spring.datasource.url",      postgres::getJdbcUrl);
        registry.add("spring.datasource.username",  postgres::getUsername);
        registry.add("spring.datasource.password",  postgres::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.jpa.properties.hibernate.default_schema", () -> "manacommunity");
    }

    @Test
    @DisplayName("Spring context loads successfully")
    void contextLoads() {
        // Passes if no exception is thrown during context startup
    }
}
