package com.manacommunity.api.platform.policy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.search.SearchIndex;
import com.manacommunity.api.search.SearchIndexRepository;
import com.manacommunity.api.search.SearchIndexService;
import com.manacommunity.api.search.SearchModule;
import com.manacommunity.api.search.SearchVisibility;
import com.manacommunity.api.search.SearchableItem;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@DisplayName("ResourceAccessPolicy & SearchIndex geo/visibility integration tests")
class ResourceAccessPolicyAndSearchTest {

    @Test
    @DisplayName("Blocks sensitive resource types (PERSON, DOCUMENT, VOTE) from ever becoming PUBLIC")
    void blocksSensitiveTypesFromPublic() {
        ResourceAccessPolicyRepository repo = mock(ResourceAccessPolicyRepository.class);
        ResourceAccessPolicyService service = new ResourceAccessPolicyService(repo);

        for (String type : List.of("PERSON", "DOCUMENT", "VOTE", "VISITOR", "FINANCE")) {
            assertThrows(IllegalArgumentException.class, () ->
                    service.upsert(type, 10L, 1L, 1L, true, "PUBLIC", true, 5, null, null));
        }

        // Even a pre-existing rogue PUBLIC row for PERSON is clamped back to COMMUNITY_ONLY
        when(repo.findByResourceTypeAndResourceId("PERSON", 55L))
                .thenReturn(Optional.of(ResourceAccessPolicy.builder()
                        .resourceType("PERSON").resourceId(55L).visibilityTier("PUBLIC").build()));
        assertEquals("COMMUNITY_ONLY", service.effectiveTier("PERSON", 55L));
    }

    @Test
    @DisplayName("Rejects cross-community admin editing another community's policy")
    void rejectsCrossCommunityEdit() {
        ResourceAccessPolicyRepository repo = mock(ResourceAccessPolicyRepository.class);
        when(repo.findByResourceTypeAndResourceId("MARKETPLACE_LISTING", 77L))
                .thenReturn(Optional.of(ResourceAccessPolicy.builder()
                        .resourceType("MARKETPLACE_LISTING")
                        .resourceId(77L)
                        .ownerCommunityId(10L)
                        .visibilityTier("COMMUNITY_ONLY")
                        .build()));
        ResourceAccessPolicyService service = new ResourceAccessPolicyService(repo);

        assertThrows(AccessDeniedException.class, () ->
                service.upsert("MARKETPLACE_LISTING", 77L, 20L, 20L, false, "PUBLIC", true, null, "Hyderabad", "500049"));
        verify(repo, never()).save(any());
    }

    @Test
    @DisplayName("SearchIndexService promotes opted-in vertical listing to PUBLIC and populates geo columns from Community")
    void searchIndexAppliesPolicyAndCommunityGeo() {
        SearchIndexRepository indexRepo = mock(SearchIndexRepository.class);
        ResourceAccessPolicyRepository policyRepo = mock(ResourceAccessPolicyRepository.class);
        CommunityRepository communityRepo = mock(CommunityRepository.class);

        SearchIndexService service = new SearchIndexService(indexRepo, List.of(), new ObjectMapper());
        ReflectionTestUtils.setField(service, "resourceAccessPolicyRepository", policyRepo);
        ReflectionTestUtils.setField(service, "communityRepository", communityRepo);

        when(indexRepo.findByCommunityIdAndModuleAndEntityId(10L, SearchModule.HOME_SERVICE, "501"))
                .thenReturn(Optional.empty());
        when(policyRepo.findByResourceTypeAndResourceId("HOME_SERVICE", 501L))
                .thenReturn(Optional.of(ResourceAccessPolicy.builder()
                        .resourceType("HOME_SERVICE")
                        .resourceId(501L)
                        .ownerCommunityId(10L)
                        .visibilityTier("PUBLIC")
                        .allowExternal(true)
                        .build()));
        Community comm = Community.builder()
                .id(10L).name("Green Oaks").type("APARTMENT")
                .city("Hyderabad").area("Miyapur").latitude(17.4969).longitude(78.3614).build();
        when(communityRepo.findById(10L)).thenReturn(Optional.of(comm));

        service.index(new SearchableItem(
                10L, SearchModule.HOME_SERVICE, "501",
                "Ramesh Plumbing", "Plumber", "Fast home plumbing",
                List.of("plumbing"), null, "HOME_SERVICE", "501",
                SearchVisibility.COMMUNITY, 99L, Map.of("rating", "4.8")
        ));

        ArgumentCaptor<SearchIndex> captor = ArgumentCaptor.forClass(SearchIndex.class);
        verify(indexRepo).save(captor.capture());
        SearchIndex saved = captor.getValue();
        assertEquals(SearchVisibility.PUBLIC, saved.getVisibility());
        assertEquals("Hyderabad", saved.getCity());
        assertEquals("Miyapur", saved.getArea());
        assertEquals(17.4969, saved.getLatitude());
        assertEquals(78.3614, saved.getLongitude());
    }

    @Test
    @DisplayName("SearchIndexService clamps PERSON to COMMUNITY even with rogue PUBLIC policy and honors INVITE_ONLY")
    void searchIndexEnforcesPrivacyFloor() {
        SearchIndexRepository indexRepo = mock(SearchIndexRepository.class);
        ResourceAccessPolicyRepository policyRepo = mock(ResourceAccessPolicyRepository.class);
        CommunityRepository communityRepo = mock(CommunityRepository.class);

        SearchIndexService service = new SearchIndexService(indexRepo, List.of(), new ObjectMapper());
        ReflectionTestUtils.setField(service, "resourceAccessPolicyRepository", policyRepo);
        ReflectionTestUtils.setField(service, "communityRepository", communityRepo);

        when(indexRepo.findByCommunityIdAndModuleAndEntityId(10L, SearchModule.PERSON, "9"))
                .thenReturn(Optional.empty());
        when(policyRepo.findByResourceTypeAndResourceId("PERSON", 9L))
                .thenReturn(Optional.of(ResourceAccessPolicy.builder()
                        .resourceType("PERSON").resourceId(9L).visibilityTier("PUBLIC").build()));
        when(indexRepo.findByCommunityIdAndModuleAndEntityId(10L, SearchModule.MARKETPLACE_LISTING, "42"))
                .thenReturn(Optional.empty());
        when(policyRepo.findByResourceTypeAndResourceId("MARKETPLACE_LISTING", 42L))
                .thenReturn(Optional.of(ResourceAccessPolicy.builder()
                        .resourceType("MARKETPLACE_LISTING").resourceId(42L).visibilityTier("INVITE_ONLY").build()));

        service.index(new SearchableItem(
                10L, SearchModule.PERSON, "9", "Resident", "", "", List.of(), null,
                "PERSON", "9", SearchVisibility.PUBLIC, 9L, Map.of()
        ));
        service.index(new SearchableItem(
                10L, SearchModule.MARKETPLACE_LISTING, "42", "Sofa", "", "", List.of(), null,
                "MARKETPLACE_LISTING", "42", SearchVisibility.PUBLIC, 9L, Map.of("city", "Pune")
        ));

        ArgumentCaptor<SearchIndex> captor = ArgumentCaptor.forClass(SearchIndex.class);
        verify(indexRepo, times(2)).save(captor.capture());
        List<SearchIndex> saved = captor.getAllValues();
        assertEquals(SearchVisibility.COMMUNITY, saved.get(0).getVisibility());
        assertEquals(SearchVisibility.MEMBERS_ONLY, saved.get(1).getVisibility());
        assertEquals("Pune", saved.get(1).getCity());
    }
}
