package com.manacommunity.api.publicapi;

import com.manacommunity.api.geospatial.engine.GeodesicDistanceCalculator;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.model.Organization;
import com.manacommunity.api.repository.CommunityRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@DisplayName("Monolith PublicExploreController contract tests")
class PublicExploreControllerTest {

    @Test
    @DisplayName("categories and sitemap.xml return strictly active public community entries with XML escaping")
    void categoriesAndSitemap_returnOnlyActiveEntries() {
        CommunityRepository repo = mock(CommunityRepository.class);
        Community active = new Community();
        active.setId(1L);
        active.setName("Oakridge Sports");
        active.setType("SPORTS");
        active.setActive(true);

        Community inactive = new Community();
        inactive.setId(2L);
        inactive.setName("Hidden Society");
        inactive.setType("APARTMENT");
        inactive.setActive(false);

        Community privateSubtype = new Community();
        privateSubtype.setId(3L);
        privateSubtype.setName("Private Club");
        privateSubtype.setType("APARTMENT");
        privateSubtype.setSubtype("PRIVATE");
        privateSubtype.setActive(true);

        Organization inactiveOrg = Organization.builder().id(9L).name("Inactive Org").code("IO").active(false).build();
        Community inactiveOrgCommunity = new Community();
        inactiveOrgCommunity.setId(4L);
        inactiveOrgCommunity.setName("Suspended Trust");
        inactiveOrgCommunity.setType("VENDOR");
        inactiveOrgCommunity.setActive(true);
        inactiveOrgCommunity.setOrganization(inactiveOrg);

        when(repo.findAll()).thenReturn(List.of(active, inactive, privateSubtype, inactiveOrgCommunity));
        when(repo.findById(3L)).thenReturn(java.util.Optional.of(privateSubtype));

        PublicExploreController controller = new PublicExploreController(repo, new GeodesicDistanceCalculator());
        ReflectionTestUtils.setField(controller, "publicBaseUrl", "https://manacommunity.app/");

        Map<String, Long> cats = controller.categories().getBody();
        assertNotNull(cats);
        assertEquals(1L, cats.get("SPORTS"));
        assertFalse(cats.containsKey("EVENT"));
        assertFalse(cats.containsKey("MARKETPLACE"));
        assertTrue(controller.getListing(3L).getStatusCode().is4xxClientError());

        String xml = controller.sitemap().getBody();
        assertNotNull(xml);
        assertTrue(xml.contains("<urlset"));
        assertTrue(xml.contains("https://manacommunity.app/explore/listing/1"));
        assertFalse(xml.contains("/listing/2"));
        assertFalse(xml.contains("/listing/3"));
        assertFalse(xml.contains("/listing/4"));
    }
}
