package com.manacommunity.api.payments.config;

import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.web.client.RestTemplate;

import java.time.Duration;
import java.util.Arrays;
import java.util.Locale;
import java.util.Set;

/**
 * Provides the RestTemplate used exclusively for Cashfree PG API calls.
 * A dedicated bean keeps timeouts and error handling isolated from
 * other HTTP clients in the application.
 */
@Configuration
@ConditionalOnProperty(name = "app.cashfree.enabled", havingValue = "true")
public class CashfreeClientConfig {

    private static final Set<String> DEV_PROFILES = Set.of("dev", "test", "local");

    @Autowired(required = false)
    private CashfreeProperties properties;

    @Autowired(required = false)
    private Environment environment;

    @PostConstruct
    void validateOnStartup() {
        if (environment != null && properties != null) {
            validateConfiguration(environment.getActiveProfiles(), properties);
        }
    }

    @Bean("cashfreeRestTemplate")
    public RestTemplate cashfreeRestTemplate(RestTemplateBuilder builder) {
        if (environment != null && properties != null) {
            validateConfiguration(environment.getActiveProfiles(), properties);
        }
        return builder
                .connectTimeout(Duration.ofSeconds(10))
                .readTimeout(Duration.ofSeconds(30))
                .build();
    }

    public static void validateConfiguration(String[] activeProfiles, CashfreeProperties props) {
        if (props == null || !props.isEnabled()) {
            return;
        }
        boolean isDevProfile = activeProfiles == null
                || activeProfiles.length == 0
                || Arrays.stream(activeProfiles).anyMatch(DEV_PROFILES::contains);
        if (isDevProfile) {
            return;
        }
        if (isBlankOrPlaceholder(props.getAppId())
                || isBlankOrPlaceholder(props.getSecretKey())
                || isBlankOrPlaceholder(props.getWebhookSecret())) {
            throw new IllegalStateException(
                    "Cashfree credentials (CASHFREE_APP_ID, CASHFREE_SECRET_KEY, CASHFREE_WEBHOOK_SECRET) "
                            + "must be configured without placeholders when app.cashfree.enabled=true outside dev/test/local profiles");
        }
        boolean isProdProfile = Arrays.stream(activeProfiles).anyMatch("prod"::equals);
        if (isProdProfile && (props.getBaseUrl() == null
                || props.getBaseUrl().isBlank()
                || props.getBaseUrl().toLowerCase(Locale.ROOT).contains("sandbox.cashfree.com"))) {
            throw new IllegalStateException(
                    "CASHFREE_BASE_URL must point to the production Cashfree endpoint (https://api.cashfree.com/pg) when prod profile is active");
        }
    }

    private static boolean isBlankOrPlaceholder(String value) {
        return value == null || value.isBlank()
                || value.toLowerCase(Locale.ROOT).contains("placeholder");
    }
}
