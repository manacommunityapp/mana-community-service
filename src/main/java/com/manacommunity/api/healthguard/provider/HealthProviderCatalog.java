package com.manacommunity.api.healthguard.provider;

import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Canonical catalog of wearable/health providers, supported consent scopes,
 * and normalized observation types across HealthGuard.
 */
public final class HealthProviderCatalog {

    public static final String HEALTH_CONNECT = "HEALTH_CONNECT";
    public static final String APPLE_HEALTH = "APPLE_HEALTH";
    public static final String FITBIT = "FITBIT";
    public static final String GOOGLE_FIT = "GOOGLE_FIT";
    public static final String SAMSUNG_HEALTH = "SAMSUNG_HEALTH";

    public static final String MODE_DEVICE_BRIDGE = "DEVICE_BRIDGE";
    public static final String MODE_CLOUD_OAUTH = "CLOUD_OAUTH";

    public static final Duration STALE_THRESHOLD = Duration.ofHours(24);

    public static final Set<String> SUPPORTED_SCOPES = Set.of(
            "STEPS", "WORKOUTS", "HEART_RATE", "SPO2", "SLEEP"
    );

    public static final Set<String> SUPPORTED_OBSERVATION_TYPES = Set.of(
            "STEPS", "WORKOUT", "HEART_RATE", "SPO2", "SLEEP_MINUTES"
    );

    private static final Map<String, String> TYPE_TO_SCOPE = Map.of(
            "STEPS", "STEPS",
            "WORKOUT", "WORKOUTS",
            "HEART_RATE", "HEART_RATE",
            "SPO2", "SPO2",
            "SLEEP_MINUTES", "SLEEP"
    );

    private static final Map<String, String> SCOPE_TO_TYPE = Map.of(
            "STEPS", "STEPS",
            "WORKOUTS", "WORKOUT",
            "HEART_RATE", "HEART_RATE",
            "SPO2", "SPO2",
            "SLEEP", "SLEEP_MINUTES"
    );

    public record ProviderSpec(
            String provider,
            String displayName,
            String connectionMode,
            List<String> supportedScopes,
            String unconfiguredNote
    ) {}

    public static final List<ProviderSpec> PROVIDERS = List.of(
            new ProviderSpec(
                    APPLE_HEALTH,
                    "Apple Health (HealthKit)",
                    MODE_DEVICE_BRIDGE,
                    List.of("STEPS", "WORKOUTS", "HEART_RATE", "SPO2", "SLEEP"),
                    "Synced directly from iOS HealthKit via the Mana mobile app once HealthKit entitlements and native module are enabled."
            ),
            new ProviderSpec(
                    HEALTH_CONNECT,
                    "Android Health Connect",
                    MODE_DEVICE_BRIDGE,
                    List.of("STEPS", "WORKOUTS", "HEART_RATE", "SPO2", "SLEEP"),
                    "Synced directly from Android Health Connect via the Mana mobile app once Play Health Connect permissions are enabled."
            ),
            new ProviderSpec(
                    FITBIT,
                    "Fitbit",
                    MODE_CLOUD_OAUTH,
                    List.of("STEPS", "HEART_RATE", "SPO2", "SLEEP"),
                    "Requires FITBIT_CLIENT_ID and FITBIT_CLIENT_SECRET in backend environment."
            ),
            new ProviderSpec(
                    GOOGLE_FIT,
                    "Google Fit",
                    MODE_CLOUD_OAUTH,
                    List.of("STEPS", "HEART_RATE", "SLEEP"),
                    "Requires GOOGLE_FIT_CLIENT_ID and GOOGLE_FIT_CLIENT_SECRET in backend environment (note: Google is deprecating Google Fit REST APIs in favor of Health Connect)."
            ),
            new ProviderSpec(
                    SAMSUNG_HEALTH,
                    "Samsung Health",
                    MODE_DEVICE_BRIDGE,
                    List.of("STEPS", "WORKOUTS", "HEART_RATE", "SPO2", "SLEEP"),
                    "Synced on Android via Samsung Health / Health Connect mobile bridge."
            )
    );

    private static final Map<String, ProviderSpec> PROVIDER_MAP = Map.of(
            APPLE_HEALTH, PROVIDERS.get(0),
            HEALTH_CONNECT, PROVIDERS.get(1),
            FITBIT, PROVIDERS.get(2),
            GOOGLE_FIT, PROVIDERS.get(3),
            SAMSUNG_HEALTH, PROVIDERS.get(4)
    );

    private HealthProviderCatalog() {}

    public static String normalizeProvider(String value) {
        String provider = value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
        if (!PROVIDER_MAP.containsKey(provider)) {
            throw new IllegalArgumentException("Unsupported health data provider: " + value);
        }
        return provider;
    }

    public static ProviderSpec getSpec(String provider) {
        return PROVIDER_MAP.get(normalizeProvider(provider));
    }

    public static String normalizeScope(String value) {
        String scope = value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
        if (!SUPPORTED_SCOPES.contains(scope)) {
            throw new IllegalArgumentException("Unsupported health data scope: " + value);
        }
        return scope;
    }

    public static String normalizeObservationType(String value) {
        String type = value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
        if (!SUPPORTED_OBSERVATION_TYPES.contains(type)) {
            throw new IllegalArgumentException("Unsupported health observation type: " + value);
        }
        return type;
    }

    public static String scopeForObservationType(String normalizedType) {
        String scope = TYPE_TO_SCOPE.get(normalizedType);
        if (scope == null) {
            throw new IllegalArgumentException("Unsupported health observation type: " + normalizedType);
        }
        return scope;
    }

    public static String observationTypeForScope(String normalizedScope) {
        String type = SCOPE_TO_TYPE.get(normalizedScope);
        if (type == null) {
            throw new IllegalArgumentException("Unsupported health data scope: " + normalizedScope);
        }
        return type;
    }
}
