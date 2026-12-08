package com.manacommunity.api.healthguard.dto;

import lombok.Builder;

@Builder
public record ProviderConnectUrlResponse(
        String provider,
        String authorizationUrl,
        String state
) {}
