package com.manacommunity.api.slice.repository;

import com.manacommunity.api.emergency.dto.SosIncidentResponse;
import com.manacommunity.api.emergency.engine.GateLockdownEngine;
import com.manacommunity.api.emergency.engine.SosSlaEngine;
import com.manacommunity.api.emergency.service.MedicalRequestAlert;
import com.manacommunity.api.emergency.service.SosAlertRequested;
import com.manacommunity.api.emergency.service.SosIncidentService;
import com.manacommunity.api.health.dto.HealthDtos.EmergencyCallbackRequest;
import com.manacommunity.api.health.service.HealthDomainService;
import com.manacommunity.api.healthguard.dto.AmbulanceBookingDto;
import com.manacommunity.api.healthguard.dto.BookAmbulanceRequest;
import com.manacommunity.api.healthguard.enums.HealthGuardEnums.AmbulanceBookingStatus;
import com.manacommunity.api.healthguard.service.HealthGuardService;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.service.ExpoPushService;
import com.manacommunity.api.support.BaseRepositoryTest;
import com.manacommunity.api.support.TestDataBuilder;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Ambulance and callback requests reach the society's staff")
@RecordApplicationEvents
@Import({HealthGuardService.class, HealthDomainService.class, MedicalRequestAlert.class,
        SosIncidentService.class, SosSlaEngine.class, GateLockdownEngine.class})
class MedicalRequestReachesStaffTest extends BaseRepositoryTest {

    @Autowired private HealthGuardService healthGuard;
    @Autowired private HealthDomainService health;
    @Autowired private SosIncidentService sos;
    @Autowired private TestEntityManager em;
    @Autowired private ApplicationEvents events;
    @MockitoBean private SimpMessagingTemplate sockets;
    @MockitoBean private ExpoPushService expoPush;

    private Long society;
    private Long otherSociety;
    private AppUser resident;
    private AppUser admin;
    private AppUser noSociety;

    @BeforeEach
    void setUp() {
        Community home = em.persist(TestDataBuilder.community(null, "HOME"));
        Community away = em.persist(TestDataBuilder.community(null, "AWAY"));
        society = home.getId();
        otherSociety = away.getId();
        resident = user("resident", "9100000001", "RESIDENT", home);
        admin = user("admin", "9100000002", "ADMIN", home);
        noSociety = user("visitor", "9100000003", "RESIDENT", null);
    }

    private AppUser user(String name, String phone, String role, Community community) {
        AppUser u = TestDataBuilder.appUser(null, name + "@example.test", role);
        u.setPhone(phone);
        u.setFullName(name);
        u.setCommunity(community);
        return em.persist(u);
    }

    private AmbulanceBookingDto book() {
        BookAmbulanceRequest request = new BookAmbulanceRequest();
        request.setPickupAddress("Tower A, Flat 402");
        request.setPatientName("Ravi");
        request.setPatientPhone("9000000001");
        request.setEmergencyDescription("Chest pain");
        return healthGuard.bookAmbulance(resident.getId(), request);
    }

    @Test
    void anAmbulanceRequestAlertsStaffWithWhatTheyNeed() {
        book();

        assertThat(events.stream(SosAlertRequested.class)).singleElement().satisfies(alert -> {
            assertThat(alert.communityId()).isEqualTo(society);
            assertThat(alert.location()).isEqualTo("Tower A, Flat 402");
        });
        assertThat(sos.getActiveIncidents(society)).singleElement().satisfies(incident -> {
            assertThat(incident.emergencyType()).isEqualTo("MEDICAL");
            assertThat(incident.lockdownInitiated()).isFalse();
            assertThat(incident.notes()).contains("AMBULANCE REQUESTED", "phone 108", "Ravi", "9000000001", "Chest pain");
        });
        assertThat(sos.getActiveIncidents(otherSociety)).isEmpty();
    }

    @Test
    void aCallbackRequestAlertsStaffWithTheNumberToCall() {
        health.requestEmergencyCallback(society, resident.getId(), EmergencyCallbackRequest.builder()
                .callerName("Asha").callerPhone("9000000002").emergencyDescription("Fainted").address("Clubhouse").build());

        assertThat(events.stream(SosAlertRequested.class)).hasSize(1);
        assertThat(sos.getActiveIncidents(society)).extracting(SosIncidentResponse::notes).singleElement().asString()
                .contains("CALL BACK", "Asha", "9000000002", "Fainted");
    }

    @Test
    void veryLongDetailsStillReachStaff() {
        BookAmbulanceRequest request = new BookAmbulanceRequest();
        request.setPickupAddress("A".repeat(400));
        request.setPatientName("C".repeat(250));
        request.setPatientPhone("9000000001 / 9000000002");
        request.setEmergencyDescription("B".repeat(900));

        healthGuard.bookAmbulance(resident.getId(), request);
        health.requestEmergencyCallback(society, resident.getId(), EmergencyCallbackRequest.builder()
                .callerName("C".repeat(250)).callerPhone("9000000001 / 9000000002")
                .emergencyDescription("B".repeat(1500)).address("A".repeat(700)).build());
        em.flush();

        assertThat(sos.getActiveIncidents(society)).extracting(SosIncidentResponse::notes).hasSize(2)
                .allSatisfy(notes -> assertThat(notes).contains("9000000001 / 9000000002"));
    }

    @Test
    void someoneWithNoSocietyIsToldToPhoneInsteadOfWaiting() {
        BookAmbulanceRequest request = new BookAmbulanceRequest();
        request.setPickupAddress("Main road");

        assertThatThrownBy(() -> healthGuard.bookAmbulance(noSociety.getId(), request))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("Call 108");
    }

    @Test
    void cancellingOrCompletingTheRequestClosesTheAlert() {
        healthGuard.cancelAmbulanceBooking(resident.getId(), book().getId());
        assertThat(sos.getActiveIncidents(society)).isEmpty();

        Long second = book().getId();
        healthGuard.updateAmbulanceStatus(society, admin.getId(), second, AmbulanceBookingStatus.DISPATCHED);
        assertThat(sos.getActiveIncidents(society)).hasSize(1);
        healthGuard.updateAmbulanceStatus(society, admin.getId(), second, AmbulanceBookingStatus.COMPLETED);
        assertThat(sos.getActiveIncidents(society)).isEmpty();
    }

    @Test
    void staffSeeAndChangeOnlyTheirOwnSocietysRequests() {
        Long id = book().getId();

        assertThat(healthGuard.getSocietyAmbulanceBookings(society)).extracting(AmbulanceBookingDto::getId).containsExactly(id);
        assertThat(healthGuard.getSocietyAmbulanceBookings(otherSociety)).isEmpty();
        assertThatThrownBy(() -> healthGuard.updateAmbulanceStatus(otherSociety, admin.getId(), id, AmbulanceBookingStatus.CANCELLED))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
