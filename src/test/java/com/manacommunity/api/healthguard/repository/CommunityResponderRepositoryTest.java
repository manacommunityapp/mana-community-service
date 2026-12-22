package com.manacommunity.api.healthguard.repository;

import com.manacommunity.api.healthguard.entity.CommunityResponder;
import com.manacommunity.api.healthguard.enums.HealthGuardEnums.ResponderAvailability;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.support.BaseRepositoryTest;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/** Runs the community-scoped responder queries against the test database. */
class CommunityResponderRepositoryTest extends BaseRepositoryTest {

    @Autowired TestEntityManager em;
    @Autowired CommunityResponderRepository repository;

    private Community community(String name) {
        return em.persist(Community.builder().name(name).type("APARTMENT").active(true).build());
    }

    private AppUser user(String key, Community community) {
        return em.persist(AppUser.builder()
                .fullName("User " + key).email(key + "@example.test").phone("90000" + key)
                .passwordHash("x").dateOfBirth(LocalDate.of(1990, 1, 1)).gender("OTHER")
                .community(community).build());
    }

    private void responder(AppUser user, boolean active, ResponderAvailability status) {
        em.persist(CommunityResponder.builder().userId(user.getId()).isActive(active).availabilityStatus(status).build());
    }

    @Test
    void findsOnlyActiveAvailableRespondersInTheSameCommunity() {
        Community ours = community("Ours");
        Community theirs = community("Theirs");
        AppUser available = user("00001", ours);
        AppUser busy = user("00002", ours);
        AppUser inactive = user("00003", ours);
        AppUser elsewhere = user("00004", theirs);
        AppUser noCommunity = user("00005", null);
        responder(available, true, ResponderAvailability.AVAILABLE);
        responder(busy, true, ResponderAvailability.BUSY);
        responder(inactive, false, ResponderAvailability.AVAILABLE);
        responder(elsewhere, true, ResponderAvailability.AVAILABLE);
        responder(noCommunity, true, ResponderAvailability.AVAILABLE);
        em.flush();

        assertThat(repository.findActiveResponderUserIdsInCommunity(ours.getId(), ResponderAvailability.AVAILABLE))
                .containsExactly(available.getId());
        assertThat(repository.countActiveRespondersInCommunity(ours.getId(), ResponderAvailability.AVAILABLE))
                .isEqualTo(1L);
        assertThat(repository.findActiveResponderUserIdsInCommunity(theirs.getId(), ResponderAvailability.AVAILABLE))
                .containsExactly(elsewhere.getId());
    }
}
