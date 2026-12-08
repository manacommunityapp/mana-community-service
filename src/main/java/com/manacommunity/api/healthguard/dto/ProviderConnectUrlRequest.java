package com.manacommunity.api.healthguard.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class ProviderConnectUrlRequest {
    @NotBlank
    @Size(max = 512)
    private String redirectUri;
}
