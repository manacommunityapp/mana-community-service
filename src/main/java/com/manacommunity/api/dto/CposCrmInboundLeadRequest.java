package com.manacommunity.api.dto;

import lombok.Data;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@Data
public class CposCrmInboundLeadRequest {
    @NotBlank @Size(max = 200)
    private String name;
    @Size(max = 30)
    private String phone;
    @Email @Size(max = 320)
    private String email;
    @Min(0)
    private Double budgetLakhs;
    @Size(max = 40)
    private String propertyType;
    @Size(max = 40)
    private String portal;       // "99ACRES" | "MAGICBRICKS" | "HOUSING" | "NOBROKER" | "FACEBOOK_AD"
    @Size(max = 120)
    private String portalLeadId; // external lead ID for dedup
}
