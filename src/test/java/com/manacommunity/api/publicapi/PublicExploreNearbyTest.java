package com.manacommunity.api.publicapi;

import com.manacommunity.api.exception.GlobalExceptionHandler;
import com.manacommunity.api.geospatial.engine.GeodesicDistanceCalculator;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.repository.CommunityRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@DisplayName("Public Explore: communities near a point")
class PublicExploreNearbyTest {

    private static final String NEARBY = "/api/public/v1/explore/nearby";

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        CommunityRepository repo = mock(CommunityRepository.class);
        // One hundredth of a degree of latitude is about 1.1 km.
        List<Community> communities = List.of(
                community(1, "Far", "APARTMENT", true, 17.60, 78.35),
                community(2, "Near", "APARTMENT", true, 17.51, 78.35),
                community(3, "Next door", "SPORTS", true, 17.491, 78.35),
                community(4, "Closed", "APARTMENT", false, 17.49, 78.35),
                community(5, "No position", "APARTMENT", true, null, null),
                community(6, "Other city", "APARTMENT", true, 12.97, 77.59));
        when(repo.findAll()).thenReturn(communities);
        mvc = MockMvcBuilders
                .standaloneSetup(new PublicExploreController(repo, new GeodesicDistanceCalculator()))
                .setControllerAdvice(new GlobalExceptionHandler())
                .defaultRequest(get("/").accept(MediaType.APPLICATION_JSON))
                .build();
    }

    @Test
    void listsActiveCommunitiesInsideTheRadiusNearestFirst() throws Exception {
        mvc.perform(get(NEARBY).param("lat", "17.49").param("lng", "78.35").param("radiusKm", "15"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results[*].title", contains("Next door", "Near", "Far")))
                .andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.facets.byModule.SPORTS").value(1));
    }

    @Test
    void aSmallerRadiusLeavesOutTheFarOnes() throws Exception {
        mvc.perform(get(NEARBY).param("lat", "17.49").param("lng", "78.35").param("radiusKm", "5"))
                .andExpect(jsonPath("$.results[*].title", contains("Next door", "Near")));
    }

    @Test
    void usesFifteenKilometresAndFiltersByType() throws Exception {
        mvc.perform(get(NEARBY).param("lat", "17.49").param("lng", "78.35").param("type", "sports"))
                .andExpect(jsonPath("$.results[*].title", contains("Next door")))
                .andExpect(jsonPath("$.total").value(1));
    }

    @Test
    void doesNotGiveAwayTheExactPositionOfACommunity() throws Exception {
        mvc.perform(get(NEARBY).param("lat", "17.49").param("lng", "78.35"))
                .andExpect(jsonPath("$.total").value(3))
                .andExpect(content().string(not(containsString("17.51"))))
                .andExpect(content().string(not(containsString("latitude"))));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "?lat=91&lng=78", "?lat=17&lng=181", "?lat=NaN&lng=78", "?lat=abc&lng=78", "?lng=78",
            "?lat=17&lng=78&radiusKm=0", "?lat=17&lng=78&radiusKm=-5", "?lat=17&lng=78&radiusKm=101",
            "?lat=17&lng=78&radiusKm=NaN"
    })
    void refusesALocationOrDistanceThatMakesNoSense(String query) throws Exception {
        mvc.perform(get(NEARBY + query)).andExpect(status().isBadRequest());
    }

    private static Community community(long id, String name, String type, boolean active, Double lat, Double lng) {
        Community community = new Community();
        community.setId(id);
        community.setName(name);
        community.setType(type);
        community.setActive(active);
        community.setLatitude(lat);
        community.setLongitude(lng);
        return community;
    }
}
