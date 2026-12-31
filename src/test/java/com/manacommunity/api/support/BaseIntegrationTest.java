package com.manacommunity.api.support;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.client.reactive.JdkClientHttpConnector;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Base class for full-stack integration tests.
 *
 * - Shares a singleton PostgreSQL container via {@link PostgresIntegrationContainer}
 * - Boots the full Spring context on a random port
 *
 * Run integration tests separately:
 *   mvn failsafe:integration-test  (or -Dgroups=integration)
 *
 * These tests are tagged @Tag("integration") and excluded from the
 * default Surefire run.
 */
@Tag("integration")
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
        "spring.flyway.enabled=false",
        "app.security.jwt.secret=dGVzdC1zZWNyZXQta2V5LWZvci1pbnRlZ3JhdGlvbi10ZXN0cy0xMjM0NTY3ODkw",
        "spring.jpa.hibernate.ddl-auto=update",
        "spring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.PostgreSQLDialect"
    }
)
public abstract class BaseIntegrationTest {

    @DynamicPropertySource
    static void overrideDataSource(DynamicPropertyRegistry registry) {
        var postgres = PostgresIntegrationContainer.getInstance();
        registry.add("spring.datasource.url",     postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.jpa.properties.hibernate.default_schema", () -> "manacommunity");
        // Create the schema and enum domains before Hibernate runs
        registry.add("spring.sql.init.mode", () -> "always");
        registry.add("spring.sql.init.separator", () -> ";;");
        registry.add("spring.sql.init.schema-locations", () -> "classpath:sql/init-schema-pg.sql");
    }

    @LocalServerPort
    private int port;

    protected WebTestClient webTestClient;

    @BeforeEach
    void initWebTestClient() {
        this.webTestClient = WebTestClient.bindToServer(new JdkClientHttpConnector())
                .baseUrl("http://localhost:" + port)
                .build();
    }
}
