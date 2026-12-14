package com.manacommunity.api.support;

import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.test.context.ActiveProfiles;

/**
 * Base class for all @DataJpaTest repository tests.
 *
 * Uses H2 (PostgreSQL-mode) configured in application-test.yaml.
 * Replace.NONE tells Spring to use our configured H2 instead of
 * auto-replacing with its own embedded DB.
 *
 * Schema is created by src/test/resources/sql/init-schema.sql
 * before Hibernate runs DDL.
 */
@DataJpaTest
@ActiveProfiles("test")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@org.springframework.context.annotation.Import(BaseRepositoryTest.RepositoryNames.class)
public abstract class BaseRepositoryTest {

    /**
     * Names repositories by their full class name, as the running server does. By short name, two that share one
     * (there are several) replace each other, and which of them survives changes from run to run.
     */
    @org.springframework.boot.test.context.TestConfiguration
    @org.springframework.data.jpa.repository.config.EnableJpaRepositories(basePackages = "com.manacommunity.api",
            nameGenerator = org.springframework.context.annotation.FullyQualifiedAnnotationBeanNameGenerator.class)
    static class RepositoryNames {
    }
}
