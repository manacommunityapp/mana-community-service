package com.manacommunity.api.response;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.manacommunity.api.dto.BlockConfigResponse;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * Lightweight DTO returned for community dropdowns.
 * Exposes only what the signup form needs.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class CommunityResponse {
    private Long id;
    private String name;
    private String type;   // APARTMENT | RESIDENTIAL_ASSOCIATION | RWA | COLLEGE | SCHOOL | SPORTS | VENDOR_HUB | OFFICE
    private String city;
    private String state;
    private String area;
    private String subtype;
    private String inviteCode;
    private Boolean active;
    private List<String> enabledModules;
    /** Block → floor → flat hierarchy. Populated only for APARTMENT communities. */
    private List<BlockConfigResponse> blockConfigs;
}
