package com.manacommunity.api.partnerapi.config;

import org.springdoc.core.models.GroupedOpenApi;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class PartnerEcosystemOpenApiConfig {

    @Bean
    public GroupedOpenApi partnerEcosystemApiGroup() {
        return GroupedOpenApi.builder()
                .group("Partner & Integration Ecosystem API")
                .pathsToMatch(
                        "/api/v1/partners/**",
                        "/api/v1/hardware/**",
                        "/api/v2/hardware/**",
                        "/api/v1/integrations/**",
                        "/api/gate/**",
                        "/api/v1/edge/**"
                )
                .build();
    }
}
