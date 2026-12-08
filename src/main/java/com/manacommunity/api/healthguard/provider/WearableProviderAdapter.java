package com.manacommunity.api.healthguard.provider;

import com.manacommunity.api.healthguard.dto.HealthObservationBatchRequest;
import com.manacommunity.api.healthguard.entity.WearableProviderConnection;

import java.time.OffsetDateTime;
import java.util.List;

public interface WearableProviderAdapter {

    String getProvider();

    String getConnectionMode();

    boolean isConfigured();

    default String buildAuthorizationUrl(Long userId, String state, String redirectUri) {
        throw new UnsupportedOperationException(getProvider() + " uses device-bridge sync rather than server OAuth");
    }

    default ProviderTokenResult exchangeCode(String code, String redirectUri) {
        throw new UnsupportedOperationException(getProvider() + " uses device-bridge sync rather than server OAuth");
    }

    default ProviderTokenResult refreshToken(String refreshToken) {
        throw new UnsupportedOperationException(getProvider() + " does not support token refresh");
    }

    default ProviderSyncResult syncLatest(WearableProviderConnection connection, OffsetDateTime from, OffsetDateTime to) {
        return new ProviderSyncResult(List.of(), null, connection.getSyncCursor());
    }

    record ProviderTokenResult(
            String accessToken,
            String refreshToken,
            OffsetDateTime expiresAt,
            String externalUserId,
            List<String> grantedScopes
    ) {}

    record ProviderSyncResult(
            List<HealthObservationBatchRequest.Observation> observations,
            ProviderTokenResult refreshedTokens,
            String nextCursor
    ) {}
}
