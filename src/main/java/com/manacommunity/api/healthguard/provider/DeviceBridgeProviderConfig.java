package com.manacommunity.api.healthguard.provider;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Registers device-bridge adapters for mobile-originated health platforms
 * (Apple HealthKit, Android Health Connect, Samsung Health).
 */
@Configuration
public class DeviceBridgeProviderConfig {

    @Bean
    public WearableProviderAdapter healthConnectProviderAdapter() {
        return new DeviceBridgeProviderAdapter(HealthProviderCatalog.HEALTH_CONNECT);
    }

    @Bean
    public WearableProviderAdapter appleHealthProviderAdapter() {
        return new DeviceBridgeProviderAdapter(HealthProviderCatalog.APPLE_HEALTH);
    }

    @Bean
    public WearableProviderAdapter samsungHealthProviderAdapter() {
        return new DeviceBridgeProviderAdapter(HealthProviderCatalog.SAMSUNG_HEALTH);
    }

    public static final class DeviceBridgeProviderAdapter implements WearableProviderAdapter {
        private final String provider;

        public DeviceBridgeProviderAdapter(String provider) {
            this.provider = HealthProviderCatalog.normalizeProvider(provider);
        }

        @Override
        public String getProvider() {
            return provider;
        }

        @Override
        public String getConnectionMode() {
            return HealthProviderCatalog.MODE_DEVICE_BRIDGE;
        }

        @Override
        public boolean isConfigured() {
            return true;
        }
    }
}
