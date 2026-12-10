package com.manacommunity.api.platform.tenant;

import com.manacommunity.api.model.Community;
import com.manacommunity.api.resident.model.CommunityFlat;
import com.manacommunity.api.resident.repository.CommunityFlatRepository;
import org.junit.jupiter.api.Test;
import com.manacommunity.api.ManaCommunityServiceApplication;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that community_flat queries for community A return nothing when the
 * repository is called with community B's ID, ensuring no cross-community leakage.
 */
@DataJpaTest
@ActiveProfiles("test")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
// Named explicitly: otherwise Spring picks up the narrow configuration nested in DomainModulesCrossCommunityTest.
@ContextConfiguration(classes = ManaCommunityServiceApplication.class)
class FlatCrossCommunityTest extends CrossCommunityTestBase {

    @Autowired
    private CommunityFlatRepository flatRepository;

    @Autowired
    private TestEntityManager em;

    @Test
    void communityB_cannotSee_communityA_flats() {
        // Arrange: persist two communities, with one flat in A
        Community communityA = community("Community A");
        Community communityB = community("Community B");

        CommunityFlat flat = CommunityFlat.builder()
                .community(communityA)
                .towerBlock("A")
                .flatNumber("101")
                .build();
        em.persist(flat);
        em.flush();

        assertThat(flatRepository.findByCommunityId(communityA.getId())).hasSize(1);

        setTenantContext(communityB.getId());

        // Act: query flats for community B
        List<CommunityFlat> results = flatRepository.findByCommunityId(communityB.getId());

        // Assert: community B sees nothing of community A
        assertThat(results).isEmpty();
    }

    private Community community(String name) {
        Community community = new Community();
        community.setName(name);
        community.setType("APARTMENT");
        return em.persist(community);
    }

    @Override
    protected void assertCommunityBCannotSeeA() {
        List<CommunityFlat> results = flatRepository.findByCommunityId(COMMUNITY_B);
        assertThat(results).isEmpty();
    }
}
