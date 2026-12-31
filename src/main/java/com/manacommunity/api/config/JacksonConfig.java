package com.manacommunity.api.config;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

@Configuration
public class JacksonConfig {

    @Bean
    @Primary
    public ObjectMapper objectMapper(
            org.springframework.beans.factory.ObjectProvider<com.manacommunity.api.media.service.MediaUrlService> mediaUrlService) {
        ObjectMapper mapper = new ObjectMapper();
        mapper.registerModule(new JavaTimeModule());
        mapper.registerModule(new com.manacommunity.api.media.config.StoredMediaUrlJacksonModule(mediaUrlService));
        mapper.registerModule(new com.manacommunity.api.common.json.UnloadedRecordJsonModule());
        mapper.registerModule(new com.manacommunity.api.hrm.config.HrRecordJsonModule());
        mapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        mapper.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        return mapper;
    }
}
