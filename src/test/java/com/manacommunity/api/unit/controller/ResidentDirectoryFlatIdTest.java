package com.manacommunity.api.unit.controller;

import com.manacommunity.api.mobile.ResidentDirectoryController;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.resident.model.CommunityFlat;
import com.manacommunity.api.resident.model.FlatMembership;
import com.manacommunity.api.resident.repository.CommunityFlatRepository;
import com.manacommunity.api.resident.repository.FlatMembershipRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/** The clubhouse counter bills a flat by its id, so directory entries must carry it. */
class ResidentDirectoryFlatIdTest {

    @Test
    void directoryEntriesCarryTheFlatId() {
        CommunityFlatRepository flats = mock(CommunityFlatRepository.class);
        FlatMembershipRepository memberships = mock(FlatMembershipRepository.class);
        LoggedInUserService users = mock(LoggedInUserService.class);
        UserPrincipal principal = mock(UserPrincipal.class);

        Community society = mock(Community.class);
        when(society.getId()).thenReturn(5L);
        AppUser caller = mock(AppUser.class);
        when(caller.getId()).thenReturn(1L);
        when(caller.getCommunity()).thenReturn(society);
        when(users.resolve(principal)).thenReturn(caller);

        CommunityFlat flat = CommunityFlat.builder().id(42L).flatNumber("302").towerBlock("B").build();
        when(flats.findByCommunityId(5L)).thenReturn(List.of(flat));
        AppUser asha = mock(AppUser.class);
        when(asha.getId()).thenReturn(9L);
        when(asha.getFullName()).thenReturn("Asha");
        when(memberships.findByFlatIdWithUser(42L)).thenReturn(List.of(FlatMembership.builder().user(asha).build()));

        List<Map<String, Object>> rows = new ResidentDirectoryController(flats, memberships, users)
                .getResidents(principal, "302", null).getBody();

        assertThat(rows).hasSize(1);
        assertThat(rows.get(0)).containsEntry("flatId", 42L).containsEntry("flatNumber", "302");
    }
}
