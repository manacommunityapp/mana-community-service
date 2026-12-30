package com.manacommunity.api.events.dto;

import com.manacommunity.api.user.model.AppUser;

/** What an event administrator needs to pick the person they are registering, and nothing more. */
public record EventUserSearchResult(Long id, String fullName, String email, String phone, String flatNo) {

    public static EventUserSearchResult of(AppUser user) {
        return new EventUserSearchResult(user.getId(), user.getFullName(), user.getEmail(), user.getPhone(), user.getFlatNo());
    }
}
