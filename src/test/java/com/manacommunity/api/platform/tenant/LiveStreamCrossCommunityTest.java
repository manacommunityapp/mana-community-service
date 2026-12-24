package com.manacommunity.api.platform.tenant;

import com.manacommunity.api.ManaCommunityServiceApplication;
import com.manacommunity.api.events.entity.EventCommunity;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.sports.dto.LiveStreamSummary;
import com.manacommunity.api.sports.model.SportsMatchStream;
import com.manacommunity.api.sports.model.StreamStatus;
import com.manacommunity.api.sports.repository.SportsMatchStreamRepository;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;

import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/** The "live now" list shows only broadcasts on air in the reader's own community. */
@DataJpaTest
@ActiveProfiles("test")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ContextConfiguration(classes = ManaCommunityServiceApplication.class)
class LiveStreamCrossCommunityTest {

    @Autowired
    private SportsMatchStreamRepository streams;

    @Autowired
    private TestEntityManager em;

    @Test
    void listsLiveEventStreamsOfOneCommunityOnly() {
        Community home = community("Home");
        Community other = community("Other");
        AppUser author = em.persist(AppUser.builder().email("author@mana.test").fullName("Author").role("ADMIN")
                .isActive(true).community(home)
                .dateOfBirth(LocalDate.of(1990, 1, 1)).gender("OTHER").phone("9000000001").passwordHash("x").build());
        EventCommunity live = event("Diwali night", home, author);
        stream(live, StreamStatus.LIVE);
        stream(event("Finished", home, author), StreamStatus.ENDED);
        stream(event("Next door", other, author), StreamStatus.LIVE);
        em.flush();

        assertThat(streams.findLiveEventStreams(home.getId()))
                .extracting(LiveStreamSummary::id, LiveStreamSummary::title)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(live.getId(), "Diwali night"));
        assertThat(streams.findLiveMatchStreams(home.getId())).isEmpty();
    }

    private void stream(EventCommunity event, StreamStatus status) {
        em.persist(SportsMatchStream.builder().eventId(event.getId()).status(status).startedAt(LocalDateTime.now()).build());
    }

    private EventCommunity event(String title, Community community, AppUser author) {
        EventCommunity event = new EventCommunity();
        event.setTitle(title);
        event.setCommunity(community);
        event.setCreatedBy(author);
        event.setStartDate(LocalDate.now());
        return em.persist(event);
    }

    private Community community(String name) {
        Community community = new Community();
        community.setName(name);
        community.setType("APARTMENT");
        return em.persist(community);
    }
}
