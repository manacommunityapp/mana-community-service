package com.manacommunity.api.slice.repository;

import com.manacommunity.api.emergency.engine.GateLockdownEngine;
import com.manacommunity.api.emergency.engine.SosSlaEngine;
import com.manacommunity.api.emergency.service.MedicalRequestAlert;
import com.manacommunity.api.emergency.service.SosAlertRequested;
import com.manacommunity.api.emergency.service.SosIncidentService;
import com.manacommunity.api.health.dto.HealthDtos.IpdAdmissionRequest;
import com.manacommunity.api.health.dto.HealthDtos.MedicineOrderDto;
import com.manacommunity.api.health.dto.HealthDtos.MedicineOrderItemDto;
import com.manacommunity.api.health.dto.HealthDtos.PlaceMedicineOrderRequest;
import com.manacommunity.api.health.service.HealthDomainService;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.notification.resident.ResidentNoticeRequested;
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

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Medicine and hospital admission requests reach the society's admins")
@RecordApplicationEvents
@Import({HealthDomainService.class, MedicalRequestAlert.class,
        SosIncidentService.class, SosSlaEngine.class, GateLockdownEngine.class})
class HealthRequestReachesOfficeTest extends BaseRepositoryTest {

    @Autowired private HealthDomainService health;
    @Autowired private TestEntityManager em;
    @Autowired private ApplicationEvents events;
    @MockitoBean private SimpMessagingTemplate sockets;
    @MockitoBean private ExpoPushService expoPush;

    private Long society;
    private AppUser resident;
    private AppUser admin;
    private AppUser unstaffed;

    @BeforeEach
    void setUp() {
        Community home = em.persist(TestDataBuilder.community(null, "HOME"));
        Community away = em.persist(TestDataBuilder.community(null, "AWAY"));
        society = home.getId();
        resident = user("resident", "9100000001", "RESIDENT", home);
        admin = user("admin", "9100000002", "ADMIN", home);
        user("guard", "9100000003", "GUARD", home);
        unstaffed = user("neighbour", "9100000004", "RESIDENT", away);
    }

    private AppUser user(String name, String phone, String role, Community community) {
        AppUser u = TestDataBuilder.appUser(null, name + "@example.test", role);
        u.setPhone(phone);
        u.setFullName(name);
        u.setCommunity(community);
        return em.persist(u);
    }

    private static PlaceMedicineOrderRequest medicines(String name, int quantity) {
        return PlaceMedicineOrderRequest.builder().deliverySlot("Evening").deliveryAddress("Tower A, Flat 402")
                .items(List.of(MedicineOrderItemDto.builder().medicineName(name).quantity(quantity)
                        .unitPrice(new BigDecimal("1.00")).build())).build();
    }

    private static IpdAdmissionRequest admission(LocalDate date) {
        return IpdAdmissionRequest.builder().patientName("Ravi").hospitalName("City Hospital").department("Cardiology")
                .admissionReason("Bypass surgery").contactPhone("9000000001").expectedAdmissionDate(date).build();
    }

    @Test
    void aMedicineRequestTellsOnlyAdminsAndIsNotRaisedAsAnSos() {
        health.placeMedicineOrder(society, resident.getId(), medicines("Paracetamol 500", 2));

        assertThat(events.stream(ResidentNoticeRequested.class)).singleElement().satisfies(notice -> {
            assertThat(notice.userId()).isEqualTo(admin.getId());
            assertThat(notice.communityId()).isEqualTo(society);
            assertThat(notice.body()).contains("resident", "9100000001", "Paracetamol 500 x 2", "Evening", "Flat 402");
        });
        assertThat(events.stream(SosAlertRequested.class)).isEmpty();
    }

    @Test
    void aPriceSentByTheAppIsNotKept() {
        health.placeMedicineOrder(society, resident.getId(), medicines("Paracetamol 500", 2));
        em.flush();
        em.clear();

        MedicineOrderDto order = health.getMyMedicineOrders(society, resident.getId()).get(0);
        assertThat(order.getTotal()).isNull();
        assertThat(order.getItems()).singleElement().satisfies(item -> assertThat(item.getUnitPrice()).isNull());
    }

    @Test
    void anAdmissionRequestTellsAdminsWithoutTheIllness() {
        health.bookIpdAdmission(society, resident.getId(), admission(LocalDate.now().plusDays(3)));

        assertThat(events.stream(ResidentNoticeRequested.class)).singleElement().satisfies(notice -> {
            assertThat(notice.userId()).isEqualTo(admin.getId());
            assertThat(notice.body()).contains("Ravi", "City Hospital", "Cardiology", "9000000001", "not been contacted")
                    .doesNotContain("Bypass");
        });
    }

    @Test
    void withNoAdminToTellTheResidentIsToldItWasNotSent() {
        assertThatThrownBy(() -> health.placeMedicineOrder(society, unstaffed.getId(), medicines("Paracetamol", 1)))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("was not sent");
        assertThatThrownBy(() -> health.bookIpdAdmission(society, unstaffed.getId(), admission(null)))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("was not sent");
    }

    @Test
    void unusableRequestsAreRefusedAndTellNobody() {
        assertThatThrownBy(() -> health.placeMedicineOrder(society, resident.getId(), new PlaceMedicineOrderRequest()))
                .hasMessageContaining("medicines");
        assertThatThrownBy(() -> health.placeMedicineOrder(society, resident.getId(), medicines(" ", 1)))
                .hasMessageContaining("name");
        assertThatThrownBy(() -> health.placeMedicineOrder(society, resident.getId(), medicines("Paracetamol", 0)))
                .hasMessageContaining("quantity");
        assertThatThrownBy(() -> health.bookIpdAdmission(society, resident.getId(), new IpdAdmissionRequest()))
                .hasMessageContaining("Patient name");
        assertThatThrownBy(() -> health.bookIpdAdmission(society, resident.getId(), admission(LocalDate.now().minusDays(3))))
                .hasMessageContaining("already passed");
        assertThat(events.stream(ResidentNoticeRequested.class)).isEmpty();
    }
}
