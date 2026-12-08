package com.manacommunity.api.healthguard.dto;

import lombok.Builder;

import java.time.OffsetDateTime;

@Builder
public record ProviderSyncResponse(
        String provider,
        String status,
        int recordsIngested,
        OffsetDateTime syncedAt,
        String error
) {}
