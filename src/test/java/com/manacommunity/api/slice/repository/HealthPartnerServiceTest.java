package com.manacommunity.api.slice.repository;

import com.manacommunity.api.health.dto.HealthDtos.LabHomeCollectionBookingRequest;
import com.manacommunity.api.health.dto.HealthDtos.LabHomeCollectionDto;
import com.manacommunity.api.health.dto.HealthPartnerDtos.*;
import com.manacommunity.api.health.enums.HealthEnums.LabCollectionStatus;
import com.manacommunity.api.health.enums.HealthEnums.ProviderCategory;
import com.manacommunity.api.health.service.HealthDomainService;
import com.manacommunity.api.health.service.HealthPartnerService;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.support.BaseRepositoryTest;
import com.manacommunity.api.support.TestDataBuilder;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Local lab & home-care partner fulfilment")
@Import({HealthPartnerService.class, HealthDomainService.class})
class HealthPartnerServiceTest extends BaseRepositoryTest {

    @Autowired private HealthPartnerService partnerService;
    @Autowired private HealthDomainService healthDomainService;
    @Autowired private TestEntityManager em;
    @MockitoBean private com.manacommunity.api.notification.AppPush push;
    @MockitoBean private com.manacommunity.api.emergency.service.MedicalRequestAlert staffAlert;

    private Long society;
    private Long otherSociety;
    private AppUser resident;
    private AppUser outsider;
    private AppUser labPartnerLogin;
    private AppUser carePartnerLogin;
    private AppUser otherPartnerLogin;

    @BeforeEach
    void setUp() {
        Community home = em.persist(TestDataBuilder.community(null, "HOME"));
        Community away = em.persist(TestDataBuilder.community(null, "AWAY"));
        society = home.getId();
        otherSociety = away.getId();
        resident = user("resident", "9100000001", home);
        outsider = user("outsider", "9100000002", away);
        labPartnerLogin = user("labpartner", "9100000003", home);
        carePartnerLogin = user("carepartner", "9100000004", home);
        otherPartnerLogin = user("otherpartner", "9100000005", home);
    }

    private AppUser user(String name, String phone, Community community) {
        AppUser u = TestDataBuilder.appUser(null, name + "@example.test", "RESIDENT");
        u.setPhone(phone);
        u.setFullName(name);
        u.setCommunity(community);
        return em.persist(u);
    }

    @Test
    @DisplayName("Residents only see packages and home-care partners verified in their society")
    void visibilityAndSocietyIsolation() {
        HealthPartnerAdminView lab = partnerService.addPartner(society, new AddPartnerRequest(
                ProviderCategory.DIAGNOSTIC_CENTER, "Apex Diagnostics", "9100000003",
                null, "Gate 1 Road", "NABL local lab", null, null, null));
        HealthPartnerAdminView care = partnerService.addPartner(society, new AddPartnerRequest(
                ProviderCategory.HOME_CARE, "CareFirst Home Nurses", "9100000004",
                null, "Sector 2", "24x7 home care", "Nurse", 350, 1400));

        partnerService.linkAccount(society, lab.id(), "9100000003");
        partnerService.linkAccount(society, care.id(), "9100000004");
        LabPackageView pkg = partnerService.createPartnerPackage(society, labPartnerLogin.getId(),
                new CreateLabPackageRequest(lab.id(), "Full Body Checkup", "FULL_BODY", 999, 1499, List.of("CBC", "Thyroid"), 24, true, 12));

        assertThat(partnerService.getVerifiedLabPackages(society)).isEmpty();
        assertThat(partnerService.getVerifiedHomecareProviders(society)).isEmpty();
        assertThatThrownBy(() -> healthDomainService.bookLabHomeCollection(society, resident.getId(),
                new LabHomeCollectionBookingRequest(pkg.id(), UUID.randomUUID(), "Tomorrow", "06:00-09:00", "Flat A-101", null)))
                .isInstanceOf(IllegalArgumentException.class);

        partnerService.setVerified(society, lab.id(), true);
        partnerService.setVerified(society, care.id(), true);

        assertThat(partnerService.getVerifiedLabPackages(society)).extracting(LabPackageView::name).containsExactly("Full Body Checkup");
        assertThat(partnerService.getVerifiedHomecareProviders(society)).extracting(HomecareProviderView::name).containsExactly("CareFirst Home Nurses");
        assertThat(partnerService.getVerifiedLabPackages(otherSociety)).isEmpty();
        assertThat(partnerService.getVerifiedHomecareProviders(otherSociety)).isEmpty();
        assertThatThrownBy(() -> partnerService.linkAccount(society, lab.id(), outsider.getPhone()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Residents book lab and home-care services, and only the linked partner can assign staff and complete them")
    void endToEndFulfilmentAndOwnership() {
        HealthPartnerAdminView lab = partnerService.addPartner(society, new AddPartnerRequest(
                ProviderCategory.DIAGNOSTIC_CENTER, "City Lab", "9100000003", null, "Tower A Gate", null, null, null, null));
        HealthPartnerAdminView care = partnerService.addPartner(society, new AddPartnerRequest(
                ProviderCategory.HOME_CARE, "SilverCare Agency", "9100000004", null, "Main Market", null, "Nurse", 400, 1500));

        partnerService.linkAccount(society, lab.id(), "9100000003");
        partnerService.linkAccount(society, care.id(), "9100000004");
        partnerService.setVerified(society, lab.id(), true);
        partnerService.setVerified(society, care.id(), true);

        LabPackageView pkg = partnerService.createPartnerPackage(society, labPartnerLogin.getId(),
                new CreateLabPackageRequest(null, "CBC Profile", "GENERAL", 450, 600, List.of("CBC"), 12, false, null));

        LabHomeCollectionDto labBooking = healthDomainService.bookLabHomeCollection(society, resident.getId(),
                new LabHomeCollectionBookingRequest(pkg.id(), UUID.randomUUID(), "Tomorrow", "6 AM - 9 AM", "Flat B-302", "Ring bell"));
        assertThat(labBooking.getPackageName()).isEqualTo("CBC Profile");
        assertThat(labBooking.getPrice()).isEqualTo(450);
        assertThat(labBooking.getStatus()).isEqualTo(LabCollectionStatus.BOOKED);

        List<PartnerLabBookingView> labOrders = partnerService.getPartnerLabBookings(society, labPartnerLogin.getId());
        assertThat(labOrders).hasSize(1);
        assertThat(partnerService.getPartnerLabBookings(society, otherPartnerLogin.getId())).isEmpty();

        assertThatThrownBy(() -> partnerService.assignLabCollector(
                society, otherPartnerLogin.getId(), labBooking.getBookingUuid(), new AssignCollectorRequest("Ramesh", "9999999999")))
                .isInstanceOf(AccessDeniedException.class);

        PartnerLabBookingView assignedLab = partnerService.assignLabCollector(
                society, labPartnerLogin.getId(), labBooking.getBookingUuid(), new AssignCollectorRequest("Ramesh", "9999999999"));
        assertThat(assignedLab.status()).isEqualTo(LabCollectionStatus.PHLEBOTOMIST_ASSIGNED);
        assertThat(assignedLab.phlebotomistName()).isEqualTo("Ramesh");

        PartnerLabBookingView readyLab = partnerService.updateLabStatus(
                society, labPartnerLogin.getId(), labBooking.getBookingUuid(),
                new UpdateLabStatusRequest(LabCollectionStatus.REPORT_READY, "https://reports.example/cbc.pdf"));
        assertThat(readyLab.status()).isEqualTo(LabCollectionStatus.REPORT_READY);
        assertThat(readyLab.reportUrl()).isEqualTo("https://reports.example/cbc.pdf");

        HomecareBookingView careBooking = partnerService.bookHomecare(society, resident.getId(),
                new BookHomecareRequest(String.valueOf(care.id()), "Asha", "Nurse", "12 Hour Shift", "2026-12-23", "09:00 AM", "Flat B-302", "Post-op"));
        assertThat(careBooking.fee()).isEqualTo(1500);
        assertThat(careBooking.status()).isEqualTo("BOOKED");

        assertThatThrownBy(() -> partnerService.assignHomecareCaregiver(
                society, otherPartnerLogin.getId(), careBooking.bookingUuid(), new AssignCaregiverRequest("Lakshmi", "8888888888")))
                .isInstanceOf(AccessDeniedException.class);

        HomecareBookingView assignedCare = partnerService.assignHomecareCaregiver(
                society, carePartnerLogin.getId(), careBooking.bookingUuid(), new AssignCaregiverRequest("Lakshmi", "8888888888"));
        assertThat(assignedCare.status()).isEqualTo("CAREGIVER_ASSIGNED");

        HomecareBookingView completedCare = partnerService.updateHomecareStatus(
                society, carePartnerLogin.getId(), careBooking.bookingUuid(), new UpdateHomecareStatusRequest("COMPLETED"));
        assertThat(completedCare.status()).isEqualTo("COMPLETED");
    }

    @Test
    @DisplayName("Residents can upload their own health records and others cannot attach records to their patient profile")
    void residentMedicalRecordUploadAndOwnership() {
        var patient = healthDomainService.addFamilyMember(society, resident.getId(),
                new com.manacommunity.api.health.dto.HealthDtos.AddPatientRequest(
                        "Child Patient", com.manacommunity.api.health.enums.HealthEnums.FamilyRelationship.CHILD,
                        java.time.LocalDate.of(2018, 5, 1), "FEMALE", "O+"));
        var saved = healthDomainService.addPatientRecord(society, resident.getId(), false,
                com.manacommunity.api.health.dto.HealthDtos.CreateMedicalRecordRequest.builder()
                        .patientId(patient.getPatientUuid())
                        .recordType(com.manacommunity.api.health.enums.HealthEnums.RecordType.PRESCRIPTION)
                        .title("Pediatric Rx")
                        .documentFileUrl("https://cdn.example/rx.jpg")
                        .build());
        assertThat(saved.getTitle()).isEqualTo("Pediatric Rx");
        assertThat(saved.getDocumentFileUrl()).isEqualTo("https://cdn.example/rx.jpg");

        assertThatThrownBy(() -> healthDomainService.addPatientRecord(society, otherPartnerLogin.getId(), false,
                com.manacommunity.api.health.dto.HealthDtos.CreateMedicalRecordRequest.builder()
                        .patientId(patient.getPatientUuid())
                        .recordType(com.manacommunity.api.health.enums.HealthEnums.RecordType.LAB_REPORT)
                        .title("Injected")
                        .build()))
                .isInstanceOf(AccessDeniedException.class);
    }
}
