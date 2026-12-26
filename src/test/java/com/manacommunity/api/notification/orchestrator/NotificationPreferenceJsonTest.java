package com.manacommunity.api.notification.orchestrator;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.notification.orchestrator.NotificationDtos.NotificationPreferenceDto;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** The web and mobile settings screens read this name; under another one, saved choices look unset. */
class NotificationPreferenceJsonTest {

    @Test
    void savedChoiceIsReturnedAsIsEnabled() {
        JsonNode json = new ObjectMapper().valueToTree(NotificationPreferenceDto.builder().isEnabled(false).build());

        assertThat(json.path("isEnabled").isBoolean()).as(json.toString()).isTrue();
        assertThat(json.path("isEnabled").asBoolean(true)).isFalse();
    }
}
