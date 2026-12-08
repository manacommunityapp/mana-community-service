package com.manacommunity.api.healthguard.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class ProviderOAuthCallbackRequest {
    @NotBlank
    @Size(max = 1024)
    private String code;

    @NotBlank
    @Size(max = 512)
    private String state;

    @NotBlank
    @Size(max = 512)
    private String redirectUri;
}
