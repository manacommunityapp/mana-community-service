package com.manacommunity.api.events;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.events.controller.EventPoojaUserRegistrationController;
import com.manacommunity.api.events.service.EventPoojaUserRegistrationService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The search an event administrator uses to register someone answers with contact details only. */
class EventUserSearchTest {

    private final AppUserRepository users = mock(AppUserRepository.class);
    private final EventPoojaUserRegistrationController controller = new EventPoojaUserRegistrationController(
            mock(EventPoojaUserRegistrationService.class), mock(LoggedInUserService.class), users);

    @Test
    void answersWithTheFieldsThePickerNeedsAndNoOthers() {
        AppUser asha = new AppUser();
        asha.setId(7L);
        asha.setFullName("Asha Rao");
        asha.setEmail("asha@example.test");
        asha.setPhone("9000000000");
        asha.setFlatNo("1204");
        asha.setPasswordHash("stored-hash");
        when(users.findByCommunityIdAndFullNameContainingIgnoreCase(3L, "Asha")).thenReturn(List.of(asha));
        UserPrincipal admin = mock(UserPrincipal.class);
        when(admin.getCommunityId()).thenReturn(3L);

        JsonNode found = new ObjectMapper().valueToTree(controller.searchUsers("Asha", admin).getBody());

        assertThat(found).hasSize(1);
        assertThat(found.get(0).fieldNames()).toIterable()
                .containsExactlyInAnyOrder("id", "fullName", "email", "phone", "flatNo");
        assertThat(found.get(0).get("fullName").asText()).isEqualTo("Asha Rao");
        assertThat(found.get(0).get("id").asLong()).isEqualTo(7L);
    }
}
