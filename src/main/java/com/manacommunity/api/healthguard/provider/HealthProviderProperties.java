package com.manacommunity.api.healthguard.provider;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "mana.health.providers")
@Getter
@Setter
public class HealthProviderProperties {

    /**
     * HMAC-SHA256 secret used to sign OAuth state tokens binding userId + provider + timestamp.
     * In production, configure WEARABLE_OAUTH_STATE_SECRET so multi-instance nodes share the same secret.
     */
    private String oauthStateSecret = "";

    private final Fitbit fitbit = new Fitbit();
    private final GoogleFit googleFit = new GoogleFit();

    @Getter
    @Setter
    public static class Fitbit {
        private String clientId = "";
        private String clientSecret = "";
        private String webhookVerificationSecret = "";
        private String authUrl = "https://www.fitbit.com/oauth2/authorize";
        private String tokenUrl = "https://api.fitbit.com/oauth2/token";
        private String apiBaseUrl = "https://api.fitbit.com";
        private String scopes = "activity heartrate oxygen_saturation sleep";
    }

    @Getter
    @Setter
    public static class GoogleFit {
        private String clientId = "";
        private String clientSecret = "";
        private String authUrl = "https://accounts.google.com/o/oauth2/v2/auth";
        private String tokenUrl = "https://oauth2.googleapis.com/token";
        private String apiBaseUrl = "https://www.googleapis.com/fitness/v1";
        private String scopes = "https://www.googleapis.com/auth/fitness.activity.read "
                + "https://www.googleapis.com/auth/fitness.heart_rate.read "
                + "https://www.googleapis.com/auth/fitness.sleep.read";
    }
}
