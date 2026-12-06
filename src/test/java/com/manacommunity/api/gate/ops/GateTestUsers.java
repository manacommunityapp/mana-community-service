package com.manacommunity.api.gate.ops;

import com.manacommunity.api.model.Community;
import com.manacommunity.api.user.model.AppUser;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Users for the gate tests: an id, a role and a society. */
public final class GateTestUsers {

    private GateTestUsers() {
    }

    public static AppUser user(long id, String role, long communityId) {
        AppUser user = mock(AppUser.class);
        Community community = mock(Community.class);
        when(community.getId()).thenReturn(communityId);
        when(user.getId()).thenReturn(id);
        when(user.getCommunity()).thenReturn(community);
        when(user.getFullName()).thenReturn(role.toLowerCase() + id);
        when(user.hasRole(role)).thenReturn(true);
        return user;
    }
}
