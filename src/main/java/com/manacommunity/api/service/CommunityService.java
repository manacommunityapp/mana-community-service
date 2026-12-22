package com.manacommunity.api.service;

import com.manacommunity.api.response.CommunityResponse;

import java.util.List;

public interface CommunityService {

    /** Returns all active communities for the signup dropdown (public view omits inviteCode). */
    List<CommunityResponse> getAllCommunities();

    default List<CommunityResponse> getAllCommunities(boolean includeInviteCode) {
        return getAllCommunities();
    }

    /** Returns communities filtered by type (APARTMENT, COLLEGE, etc.). */
    List<CommunityResponse> getCommunitiesByType(String type);

    default List<CommunityResponse> getCommunitiesByType(String type, boolean includeInviteCode) {
        return getCommunitiesByType(type);
    }

    /** Returns all communities, including inactive, for the protected platform console. */
    List<CommunityResponse> getPlatformCommunities();

    /** Creates a new community. */
    CommunityResponse createCommunity(CommunityResponse request);

    /** Updates an existing community's editable details. */
    CommunityResponse updateCommunity(Long id, CommunityResponse request);

    /** Soft-deletes a community (sets active=false; the row is preserved). */
    void deleteCommunity(Long id);

    /** Updates the list of enabled feature modules for a community. */
    CommunityResponse updateEnabledModules(Long id, List<String> modules);

    /** Returns a community by ID with modules and block config. */
    CommunityResponse getCommunityById(Long id);

    default CommunityResponse getCommunityById(Long id, boolean includeInviteCode) {
        return getCommunityById(id);
    }

    /** Checks if a block and flat number is already registered in a community. */
    boolean checkUnitExists(Long communityId, String inviteCode, String block, String flatNo);
}
