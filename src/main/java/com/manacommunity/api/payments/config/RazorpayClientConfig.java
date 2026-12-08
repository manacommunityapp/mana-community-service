package com.manacommunity.api.payments.config;

import com.razorpay.RazorpayClient;
import com.razorpay.RazorpayException;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

import java.util.Arrays;
import java.util.Locale;
import java.util.Set;

/**
 * Creates the {@link RazorpayClient} bean only when {@code app.razorpay.enabled=true}.
 * When the flag is false (default in application.yaml) the entire payment module
 * stays dormant: no beans are created, no credentials are required, the controller
 * returns 404 for every request.
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
public class RazorpayClientConfig {

    private static final Set<String> DEV_PROFILES = Set.of("dev", "test", "local");

    private final RazorpayProperties properties;

    @Autowired(required = false)
    private Environment environment;

    @PostConstruct
    void validateOnStartup() {
        if (environment != null) {
            validateConfiguration(environment.getActiveProfiles(), properties);
        }
    }

    @Bean
    @ConditionalOnProperty(name = "app.razorpay.enabled", havingValue = "true")
    public RazorpayClient razorpayClient() throws RazorpayException {
        if (environment != null) {
            validateConfiguration(environment.getActiveProfiles(), properties);
        }
        String keyPreview = properties.getKeyId().length() > 12
                ? properties.getKeyId().substring(0, 12) + "..."
                : "***";
        log.info("Initialising Razorpay client (keyId={})", keyPreview);
        return new RazorpayClient(properties.getKeyId(), properties.getKeySecret());
    }

    public static void validateConfiguration(String[] activeProfiles, RazorpayProperties props) {
        if (props == null || !props.isEnabled()) {
            return;
        }
        boolean isDevProfile = activeProfiles == null
                || activeProfiles.length == 0
                || Arrays.stream(activeProfiles).anyMatch(DEV_PROFILES::contains);
        if (isDevProfile) {
            return;
        }
        if (isBlankOrPlaceholder(props.getKeyId())
                || isBlankOrPlaceholder(props.getKeySecret())
                || isBlankOrPlaceholder(props.getWebhookSecret())) {
            throw new IllegalStateException(
                    "Razorpay credentials (RAZORPAY_KEY_ID, RAZORPAY_KEY_SECRET, RAZORPAY_WEBHOOK_SECRET) "
                            + "must be configured without placeholders when app.razorpay.enabled=true outside dev/test/local profiles");
        }
        boolean isProdProfile = Arrays.stream(activeProfiles).anyMatch("prod"::equals);
        if (isProdProfile && props.getKeyId().trim().startsWith("rzp_test_")) {
            throw new IllegalStateException(
                    "RAZORPAY_KEY_ID must use a live key (rzp_live_*) when prod profile is active and app.razorpay.enabled=true");
        }
    }

    private static boolean isBlankOrPlaceholder(String value) {
        return value == null || value.isBlank()
                || value.toLowerCase(Locale.ROOT).contains("placeholder");
    }
}
