package com.manacommunity.api.config.datasource;

import com.zaxxer.hikari.HikariDataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.jdbc.DataSourceProperties;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

import javax.sql.DataSource;
import java.util.Map;

/**
 * Activates only when {@code app.datasource.replica.url} is set.
 * When the property is absent (dev/test), Spring Boot auto-configures the
 * primary DataSource normally and no routing occurs.
 */
@Configuration
@ConditionalOnProperty(name = "app.datasource.replica.url")
public class MultiDataSourceConfig {

    @Bean
    @ConfigurationProperties("spring.datasource.hikari")
    public HikariDataSource primaryDataSource(
            @Value("${spring.datasource.url}") String url,
            @Value("${spring.datasource.username}") String username,
            @Value("${spring.datasource.password}") String password) {
        HikariDataSource ds = new HikariDataSource();
        ds.setJdbcUrl(url);
        ds.setUsername(username);
        ds.setPassword(password);
        ds.setDriverClassName("org.postgresql.Driver");
        ds.setPoolName("primary-pool");
        return ds;
    }

    @Bean
    public HikariDataSource replicaDataSource(
            @Value("${app.datasource.replica.url}") String url,
            @Value("${spring.datasource.username}") String primaryUsername,
            @Value("${spring.datasource.password}") String primaryPassword,
            @Value("${app.datasource.replica.username:}") String replicaUsername,
            @Value("${app.datasource.replica.password:}") String replicaPassword) {
        HikariDataSource ds = new HikariDataSource();
        ds.setJdbcUrl(url);
        ds.setUsername(replicaUsername.isEmpty() ? primaryUsername : replicaUsername);
        ds.setPassword(replicaPassword.isEmpty() ? primaryPassword : replicaPassword);
        ds.setDriverClassName("org.postgresql.Driver");
        ds.setReadOnly(true);
        ds.setPoolName("replica-pool");
        ds.setMaximumPoolSize(10);
        return ds;
    }

    @Bean
    @Primary
    public DataSource routingDataSource(HikariDataSource primaryDataSource, HikariDataSource replicaDataSource) {
        ReadWriteRoutingDataSource routing = new ReadWriteRoutingDataSource();
        routing.setTargetDataSources(Map.of(
                ReadWriteRoutingDataSource.PRIMARY, primaryDataSource,
                ReadWriteRoutingDataSource.REPLICA,  replicaDataSource
        ));
        routing.setDefaultTargetDataSource(primaryDataSource);
        routing.afterPropertiesSet();
        return routing;
    }
}
