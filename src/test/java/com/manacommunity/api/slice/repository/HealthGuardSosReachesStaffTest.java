package com.manacommunity.api.slice.repository;

import com.manacommunity.api.emergency.engine.GateLockdownEngine;
import com.manacommunity.api.emergency.engine.SosSlaEngine;
import com.manacommunity.api.emergency.service.MedicalRequestAlert;
import com.manacommunity.api.emergency.service.SosAlertRequested;
import com.manacommunity.api.emergency.service.SosIncidentService;
import com.manacommunity.api.healthguard.dto.EmergencyIncidentDto;
import com.manacommunity.api.healthguard.dto.TriggerSosRequest;
import com.manacommunity.api.healthguard.entity.EmergencyContact;
import com.manacommunity.api.healthguard.entity.EmergencyIncident;
import com.manacommunity.api.healthguard.enums.HealthGuardEnums.IncidentStatus;
import com.manacommunity.api.healthguard.service.HealthGuardEscalationScheduler;
import com.manacommunity.api.healthguard.service.HealthGuardService;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.model.Role;
import com.manacommunity.api.security.EncryptedStringConverter;
import com.manacommunity.api.security.FieldEncryptionService;
import com.manacommunity.api.service.ExpoPushService;
import com.manacommunity.api.support.BaseRepositoryTest;
import com.manacommunity.api.support.TestDataBuilder;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import org.junit.jupiter.api.AfterEach;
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
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("A HealthGuard SOS reaches the society's guards and admins")
@RecordApplicationEvents
@Import({HealthGuardService.class, HealthGuardEscalationScheduler.class, MedicalRequestAlert.class,
        SosIncidentService.class, SosSlaEngine.class, GateLockdownEngine.class})
class HealthGuardSosReachesStaffTest extends BaseRepositoryTest {

    @Autowired private HealthGuardService healthGuard;
    @Autowired private HealthGuardEscalationScheduler scheduler;
    @Autowired private SosIncidentService sos;
    @Autowired private AppUserRepository users;
    @Autowired private TestEntityManager em;
    @Autowired private ApplicationEvents events;
    @MockitoBean private SimpMessagingTemplate sockets;
    @MockitoBean private ExpoPushService expoPush;

    private Long society;
    private Long otherSociety;
    private AppUser resident;
    private AppUser guard;
    private AppUser admin;
    private AppUser otherAdmin;
    private AppUser noSociety;
    private Object previousEncryption;

    @AfterEach
    void restoreEncryption() {
        ReflectionTestUtils.setField(EncryptedStringConverter.class, "encryptionService", previousEncryption);
    }

    @BeforeEach
    void setUp() {
        // Emergency contacts are encrypted, and the converter holds its service in a static field.
        previousEncryption = ReflectionTestUtils.getField(EncryptedStringConverter.class, "encryptionService");
        new EncryptedStringConverter().setEncryptionService(new FieldEncryptionService("0123456789abcdef0123456789abcdef", null));
        Community home = em.persist(TestDataBuilder.community(null, "HOME"));
        Community away = em.persist(TestDataBuilder.community(null, "AWAY"));
        society = home.getId();
        otherSociety = away.getId();
        resident = user("resident", "9100000001", "RESIDENT", home);
        guard = user("guard", "9100000002", "GUARD", home);
        admin = user("admin", "9100000003", "ADMIN", home);
        otherAdmin = user("other", "9100000004", "ADMIN", away);
        noSociety = user("visitor", "9100000005", "RESIDENT", null);
        em.persist(EmergencyContact.builder().userId(resident.getId()).name("Meera").phone("9200000001")
                .notifyOnSos(true).isActive(true).priority(1).build());
    }

    private AppUser user(String name, String phone, String role, Community community) {
        AppUser u = TestDataBuilder.appUser(null, name + "@example.test", role);
        u.setPhone(phone);
        u.setFullName(name);
        u.setCommunity(community);
        return em.persist(u);
    }

    private EmergencyIncidentDto raise() {
        return healthGuard.triggerSos(resident.getId(), TriggerSosRequest.builder().description("Chest pain").build());
    }

    private EmergencyIncident stored(Long id) {
        em.flush();
        em.clear();
        return em.find(EmergencyIncident.class, id);
    }

    private Long staffAlertId() {
        return sos.getActiveIncidents(society).get(0).id();
    }

    @Test
    void guardsAndAdminsAreAlertedAndTheResidentSeesHowMany() {
        EmergencyIncidentDto raised = raise();

        assertThat(events.stream(SosAlertRequested.class)).singleElement()
                .satisfies(alert -> assertThat(alert.communityId()).isEqualTo(society));
        assertThat(sos.getActiveIncidents(society)).singleElement()
                .satisfies(alert -> assertThat(alert.notes()).contains("HEALTH SOS", "Chest pain"));
        assertThat(raised.getStaffAlerted()).isEqualTo(2);
        assertThat(raised.getAlertsSent()).isEqualTo(1);
    }

    @Test
    void staffAreFoundByEitherRoleRecordButNotWhenSuspended() {
        Role security = new Role();
        security.setName("SECURITY");
        security.setCommunityId(society);
        em.persist(security);
        AppUser fromRoleTable = user("table", "9100000006", "USER", em.find(Community.class, society));
        fromRoleTable.getUserRoles().add(security);
        AppUser severalRoles = user("several", "9100000007", "RESIDENT, SECURITY", em.find(Community.class, society));
        AppUser suspended = user("suspended", "9100000008", "SECURITY", em.find(Community.class, society));
        suspended.setIsActive(false);
        em.flush();

        assertThat(users.findActiveStaffToAlert(society, "SECURITY")).extracting(AppUser::getId)
                .containsExactlyInAnyOrder(fromRoleTable.getId(), severalRoles.getId());
        assertThat(users.findActiveStaffToAlert(otherSociety, "GUARD")).isEmpty();
    }

    @Test
    void someoneWithNoSocietyStillAlertsTheirContacts() {
        EmergencyIncidentDto raised = healthGuard.triggerSos(noSociety.getId(), TriggerSosRequest.builder().build());

        assertThat(raised.getStaffAlerted()).isZero();
        assertThat(events.stream(SosAlertRequested.class)).singleElement().satisfies(alert -> {
            assertThat(alert.communityId()).isNull();
            assertThat(alert.residentUserId()).isEqualTo(noSociety.getId());
        });
    }

    @Test
    void markingYourselfSafeOrCancellingClosesTheStaffAlert() {
        healthGuard.resolveIncident(resident.getId(), raise().getId(), null);
        assertThat(sos.getActiveIncidents(society)).isEmpty();

        Long second = raise().getId();
        healthGuard.cancelIncident(resident.getId(), second);
        assertThat(sos.getActiveIncidents(society)).isEmpty();
        assertThat(stored(second).getStatus()).isEqualTo(IncidentStatus.CANCELLED);
    }

    @Test
    void aSecondSosReplacesTheFirst() {
        raise();
        raise();

        assertThat(sos.getActiveIncidents(society)).hasSize(1);
    }

    @Test
    void whenAGuardAnswersContactsAreNotToldNobodyResponded() {
        Long id = raise().getId();
        sos.acknowledgeSos(guard, staffAlertId());
        age(id);

        scheduler.escalateUnacknowledgedIncidents();

        assertThat(stored(id).getStatus()).isEqualTo(IncidentStatus.ACKNOWLEDGED);
        assertThat(events.stream(SosAlertRequested.class)).noneMatch(SosAlertRequested::escalation);
        assertThat(healthGuard.getActiveIncident(resident.getId())).isNotNull();

        sos.resolveSos(guard, staffAlertId(), new com.manacommunity.api.emergency.dto.SosResolveRequest(null, "Helped", false));
        assertThat(stored(id).getStatus()).isEqualTo(IncidentStatus.RESOLVED);
        assertThat(healthGuard.getActiveIncident(resident.getId())).isNull();
    }

    @Test
    void anUnansweredSosAlertsEveryoneAgainAndTheResidentCanStillCloseIt() {
        Long id = raise().getId();
        age(id);

        scheduler.escalateUnacknowledgedIncidents();

        assertThat(events.stream(SosAlertRequested.class).filter(SosAlertRequested::escalation)).hasSize(1);
        assertThat(stored(id).getStatus()).isEqualTo(IncidentStatus.ESCALATED);
        assertThat(healthGuard.getActiveIncident(resident.getId()).getId()).isEqualTo(id);
        healthGuard.resolveIncident(resident.getId(), id, null);
        assertThat(sos.getActiveIncidents(society)).isEmpty();
    }

    @Test
    void adminsSeeAndCloseOnlyTheirOwnSocietysIncidents() {
        Long id = raise().getId();

        assertThat(healthGuard.getActiveIncidentsAdmin(otherSociety)).isEmpty();
        assertThat(healthGuard.getActiveIncidentsAdmin(society)).singleElement().satisfies(incident -> {
            assertThat(incident.getResidentName()).isEqualTo("resident");
            assertThat(incident.getResidentPhone()).isEqualTo("9100000001");
        });
        assertThatThrownBy(() -> healthGuard.resolveIncident(otherAdmin.getId(), id, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> healthGuard.resolveIncident(guard.getId(), id, null))
                .isInstanceOf(IllegalArgumentException.class);

        healthGuard.resolveIncident(admin.getId(), id, null);
        assertThat(sos.getActiveIncidents(society)).isEmpty();
        assertThat(healthGuard.getActiveIncidentsAdmin(society)).isEmpty();
    }

    private void age(Long id) {
        em.flush();
        em.getEntityManager().createQuery("UPDATE EmergencyIncident i SET i.triggeredAt = :t WHERE i.id = :id")
                .setParameter("t", LocalDateTime.now().minusMinutes(11)).setParameter("id", id).executeUpdate();
        em.clear();
    }
}
