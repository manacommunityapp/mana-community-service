package com.manacommunity.api.unit.access;

import com.manacommunity.api.model.Community;
import com.manacommunity.api.notification.resident.ResidentNoticeRequested;
import com.manacommunity.api.rbac.SocietyRoles;
import com.manacommunity.api.service.RolePermissionService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Who hears that someone became, or stopped being, an administrator. */
class AdministratorNoticeTest {

    private final Community own = Community.builder().id(7L).name("Own").build();
    private final AppUser asha = person(1, "Asha Rao", "COMMUNITY_ADMIN, USER");
    private final AppUser bala = person(2, "Bala Iyer", "COMMUNITY_ADMIN, USER");
    private final AppUserRepository people = mock(AppUserRepository.class);
    private final List<ResidentNoticeRequested> notices = new ArrayList<>();
    private final SocietyRoles societyRoles = new SocietyRoles(people, mock(RolePermissionService.class),
            event -> notices.add((ResidentNoticeRequested) event));

    @BeforeEach
    void twoAdministrators() {
        when(people.findActiveStaffToAlert(7L, "COMMUNITY_ADMIN")).thenReturn(List.of(asha, bala));
    }

    @Test
    void thePersonAndTheOtherAdministratorsHearOfAnAppointment() {
        societyRoles.tellOfAdministratorChange(asha, person(3, "Ravi Kumar", "COMMUNITY_ADMIN, MEMBER, USER"), List.of("MEMBER", "USER"));

        assertThat(notices).extracting(ResidentNoticeRequested::userId).containsExactly(3L, 2L);
        assertThat(notices).extracting(ResidentNoticeRequested::title).containsOnly("New administrator");
        assertThat(notices).extracting(ResidentNoticeRequested::body).containsExactly("You are now an administrator of your community.",
                "Ravi Kumar is now an administrator of your community. Changed by Asha Rao.");
    }

    @Test
    void theyHearOfARemovalToo() {
        societyRoles.tellOfAdministratorChange(asha, person(3, "Ravi Kumar", "MEMBER, USER"), List.of("COMMUNITY_ADMIN", "USER"));

        assertThat(notices).extracting(ResidentNoticeRequested::body).containsExactly("You are no longer an administrator of your community.",
                "Ravi Kumar is no longer an administrator of your community. Changed by Asha Rao.");
    }

    @Test
    void nobodyIsToldOfTheirOwnChangeOrOfOrdinaryRoles() {
        societyRoles.tellOfAdministratorChange(asha, person(1, "Asha Rao", "USER"), List.of("COMMUNITY_ADMIN", "USER"));
        assertThat(notices).extracting(ResidentNoticeRequested::userId).containsExactly(2L);

        notices.clear();
        societyRoles.tellOfAdministratorChange(asha, person(3, "Ravi Kumar", "GARDENER, USER"), List.of("USER"));
        societyRoles.tellOfAdministratorChange(asha, person(2, "Bala Iyer", "COMMUNITY_ADMIN, GARDENER"), List.of("COMMUNITY_ADMIN"));
        assertThat(notices).isEmpty();
    }

    private AppUser person(long id, String name, String roles) {
        return AppUser.builder().id(id).fullName(name).role(roles).community(own).isActive(true).build();
    }
}
