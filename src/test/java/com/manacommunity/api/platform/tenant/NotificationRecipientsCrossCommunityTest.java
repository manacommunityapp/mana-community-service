package com.manacommunity.api.platform.tenant;

import com.manacommunity.api.ManaCommunityServiceApplication;
import com.manacommunity.api.events.entity.EventBookingRegistration;
import com.manacommunity.api.events.entity.EventCommunity;
import com.manacommunity.api.events.entity.EventScheduledNotification;
import com.manacommunity.api.events.repository.EventBookingRegistrationRepository;
import com.manacommunity.api.events.repository.EventScheduledNotificationRepository;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.resident.model.CommunityFlat;
import com.manacommunity.api.resident.model.FlatMembership;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The real queries behind community alerts and event notifications, with two societies in the database. */
@DataJpaTest
@ActiveProfiles("test")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ContextConfiguration(classes = ManaCommunityServiceApplication.class)
class NotificationRecipientsCrossCommunityTest extends CrossCommunityTestBase {

    @Autowired private AppUserRepository users;
    @Autowired private EventBookingRegistrationRepository bookings;
    @Autowired private EventScheduledNotificationRepository notifications;
    @Autowired private TestEntityManager em;

    private Community a;
    private Community b;
    private int seq;

    @BeforeEach
    void societies() {
        a = community("Society A");
        b = community("Society B");
    }

    @Test
    void aCommunityAlertReachesEveryActiveMemberOfThatSocietyAndNobodyElse() {
        List<Long> expected = new ArrayList<>();
        for (int i = 0; i < 230; i++) { // more than the 200 it used to stop at
            user(b, "A", "USER");
            expected.add(user(a, "A", "USER").getId());
        }
        AppUser inactive = user(a, "A", "USER");
        inactive.setIsActive(false);
        em.flush();

        assertThat(users.findActiveMemberIds(a.getId())).containsExactlyInAnyOrderElementsOf(expected);
    }

    @Test
    void someoneWithAFlatThereIsStillAlertedAfterSwitchingSocietyUnlessRevoked() {
        AppUser switched = user(b, null, "USER");
        AppUser revoked = user(b, null, "USER");
        CommunityFlat flat = em.persist(CommunityFlat.builder().community(a).towerBlock("C").flatNumber("301").build());
        em.persist(FlatMembership.builder().user(switched).flat(flat).build());
        em.persist(FlatMembership.builder().user(revoked).flat(flat).appAccessStatus("REVOKED").build());
        em.flush();

        assertThat(users.findActiveMemberIds(a.getId())).containsExactly(switched.getId());
        assertThat(users.findActiveMemberIdsInTower(a.getId(), "c")).containsExactly(switched.getId());
        assertThat(users.findActiveMemberIdsInTower(b.getId(), "c")).isEmpty();
    }

    @Test
    void towerAndRoleAlertsIgnoreTheSameTowerAndRoleElsewhere() {
        AppUser guardA = user(a, "Tower A", "SECURITY");
        user(b, "Tower A", "SECURITY");
        user(a, "Tower B", "USER");
        em.flush();

        assertThat(users.findActiveMemberIdsInTower(a.getId(), "tower a")).containsExactly(guardA.getId());
        assertThat(users.findActiveStaffToAlert(a.getId(), "SECURITY")).extracting(AppUser::getId)
                .containsExactly(guardA.getId());
    }

    @Test
    void anEventNotificationGoesOnceToEachLiveRegistrant() {
        AppUser twice = user(a, null, "USER");
        AppUser cancelled = user(a, null, "USER");
        AppUser elsewhere = user(a, null, "USER");
        booking(7L, twice, "CONFIRMED");
        booking(7L, twice, "CONFIRMED");
        booking(7L, cancelled, "CANCELLED");
        booking(8L, elsewhere, "CONFIRMED");
        em.flush();

        assertThat(bookings.findActiveRegistrantUserIds(7L)).containsExactly(twice.getId());
    }

    @Test
    void aDueNotificationCanBeClaimedOnlyOnce() {
        LocalDateTime now = LocalDateTime.now();
        EventCommunity event = em.persist(EventCommunity.builder().title("Diwali").startDate(LocalDate.now())
                .community(a).createdBy(user(a, null, "USER")).build());
        Long due = notification(event, now.minusMinutes(1), "scheduled");
        notification(event, now.plusHours(1), "scheduled");
        notification(event, now.minusMinutes(1), "paused");
        em.flush();

        assertThat(notifications.findDueIds(now, PageRequest.of(0, 10))).containsExactly(due);
        assertThat(notifications.transition(due, List.of("scheduled"), "sending", now)).isEqualTo(1);
        assertThat(notifications.transition(due, List.of("scheduled"), "sending", now)).isZero();
        assertThat(notifications.failStuck(now.minusHours(2), now)).isZero();

        assertThat(notifications.finish(due, "sent", now, now, 3, now)).isEqualTo(1);
        EventScheduledNotification sent = notifications.findWithEvent(due).orElseThrow();
        assertThat(sent.getStatus()).isEqualTo("sent");
        assertThat(sent.getRecipientsCount()).isEqualTo(3);
    }

    @Override
    protected void assertCommunityBCannotSeeA() {
        assertThat(users.findActiveMemberIds(COMMUNITY_B)).isEmpty();
    }

    private Community community(String name) {
        Community community = new Community();
        community.setName(name);
        community.setType("APARTMENT");
        return em.persist(community);
    }

    private AppUser user(Community community, String tower, String role) {
        int n = ++seq;
        return em.persist(AppUser.builder().fullName("User " + n).email("user" + n + "@example.test")
                .phone("9" + String.format("%09d", n)).passwordHash("x").dateOfBirth(LocalDate.of(1990, 1, 1))
                .gender("OTHER").role(role).tower(tower).community(community).build());
    }

    private void booking(Long eventId, AppUser user, String status) {
        em.persist(EventBookingRegistration.builder().mainEventId(eventId).user(user).community(a)
                .activityTitle("Pooja").participantName(user.getFullName()).status(status).build());
    }

    private Long notification(EventCommunity event, LocalDateTime at, String status) {
        return em.persist(EventScheduledNotification.builder().event(event).channels("email").scheduledAt(at)
                .status(status).build()).getId();
    }
}
