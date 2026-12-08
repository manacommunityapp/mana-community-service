package com.manacommunity.api.healthguard.dto;

import lombok.Builder;

import java.time.OffsetDateTime;
import java.util.List;

@Builder
public record HealthProviderStatusDto(
        String provider,
        String displayName,
        String connectionMode,
        boolean configured,
        String status,
        String externalUserId,
        List<String> grantedScopes,
        List<String> supportedScopes,
        OffsetDateTime lastSyncedAt,
        String lastSyncStatus,
        String lastSyncError,
        boolean stale,
        long recordsSyncedTotal,
        String note
) {}
