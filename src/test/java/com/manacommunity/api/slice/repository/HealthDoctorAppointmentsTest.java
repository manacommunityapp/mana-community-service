package com.manacommunity.api.slice.repository;

import com.manacommunity.api.health.dto.HealthDoctorAdminDtos.AddDoctorRequest;
import com.manacommunity.api.health.dto.HealthDoctorAdminDtos.DoctorHoursRequest;
import com.manacommunity.api.health.dto.HealthDtos.AddPatientRequest;
import com.manacommunity.api.health.dto.HealthDtos.AppointmentDto;
import com.manacommunity.api.health.dto.HealthDtos.BookAppointmentRequest;
import com.manacommunity.api.health.dto.HealthDtos.DoctorDto;
import com.manacommunity.api.health.dto.HealthDtos.SlotDto;
import com.manacommunity.api.health.entity.HealthAppointment;
import com.manacommunity.api.health.enums.HealthEnums.AppointmentStatus;
import com.manacommunity.api.health.enums.HealthEnums.ConsultationMode;
import com.manacommunity.api.health.enums.HealthEnums.FamilyRelationship;
import com.manacommunity.api.health.repository.HealthAppointmentRepository;
import com.manacommunity.api.health.service.HealthDoctorService;
import com.manacommunity.api.health.service.HealthDomainService;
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

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Doctors and their appointments")
@Import({HealthDoctorService.class, HealthDomainService.class, com.manacommunity.api.health.service.HealthAppointmentRefund.class})
class HealthDoctorAppointmentsTest extends BaseRepositoryTest {

    @org.springframework.test.context.bean.override.mockito.MockitoBean private com.manacommunity.api.emergency.service.MedicalRequestAlert staffAlert;
    @Autowired private HealthDoctorService service;
    @Autowired private HealthDomainService health;
    @Autowired private HealthAppointmentRepository appointments;
    @Autowired private TestEntityManager em;
    @org.springframework.test.context.bean.override.mockito.MockitoBean private com.manacommunity.api.notification.AppPush push;
    @org.springframework.test.context.bean.override.mockito.MockitoBean private com.manacommunity.api.payments.service.UnifiedPaymentOrderService payments;

    private Long society;
    private Long otherSociety;
    private AppUser resident;
    private AppUser neighbour;
    private AppUser doctorLogin;
    private Long doctorId;

    @BeforeEach
    void setUp() {
        Community home = em.persist(TestDataBuilder.community(null, "HOME"));
        society = home.getId();
        otherSociety = em.persist(TestDataBuilder.community(null, "AWAY")).getId();
        resident = user("resident", "9000000011", home);
        neighbour = user("neighbour", "9000000012", home);
        doctorLogin = user("doctor", "9000000013", home);
        doctorId = service.addDoctor(society, new AddDoctorRequest("Dr. Rao", "9000000013", "General Physician", "MBBS, MD", 9,
                "KMC-1", "Karnataka Medical Council", "Rao Clinic", "12 Main Road", new BigDecimal("500"))).id();
        service.setHours(society, doctorId, hours(LocalTime.of(0, 0), LocalTime.of(1, 0)));
    }

    private AppUser user(String name, String phone, Community community) {
        AppUser user = TestDataBuilder.appUser(null, name + "@example.test", "RESIDENT");
        user.setPhone(phone);
        user.setFullName(name);
        user.setCommunity(community);
        return em.persist(user);
    }

    private static DoctorHoursRequest hours(LocalTime from, LocalTime to) {
        return new DoctorHoursRequest(Set.of(1, 2, 3, 4, 5, 6, 7), from, to, null, null, 30);
    }

    private void ready() {
        service.setVerified(society, doctorId, true);
        service.linkAccount(society, doctorId, "9000000013");
        em.flush();
        em.clear();
    }

    private SlotDto nextSlot() {
        return service.getDoctors(society).get(0).getSlots().get(0);
    }

    private static BookAppointmentRequest at(Long doctorId, SlotDto slot) {
        return BookAppointmentRequest.builder().doctorId(doctorId).slotDate(slot.date()).slotStartTime(slot.startTime()).build();
    }

    @Test
    @DisplayName("Residents see a doctor only once verified, only in their society, with real details")
    void listsVerifiedDoctors() {
        assertThat(service.getDoctors(society)).isEmpty();
        SlotDto anySlot = new SlotDto(LocalDate.now().plusDays(2), LocalTime.MIDNIGHT, LocalTime.of(0, 30));
        assertThatThrownBy(() -> service.book(society, resident, at(doctorId, anySlot))).isInstanceOf(IllegalArgumentException.class);
        ready();

        DoctorDto doctor = service.getDoctors(society).get(0);
        assertThat(doctor.getName()).isEqualTo("Dr. Rao");
        assertThat(doctor.getSpecialty()).isEqualTo("General Physician");
        assertThat(doctor.getQualifications()).containsExactly("MBBS", "MD");
        assertThat(doctor.getRegistrationNumber()).isEqualTo("KMC-1");
        assertThat(doctor.getConsultationModes()).containsExactly(ConsultationMode.IN_PERSON);
        assertThat(doctor.getSlots()).hasSizeBetween(12, 14).allMatch(s -> s.endTime().equals(s.startTime().plusMinutes(30)));
        assertThat(service.getDoctors(otherSociety)).isEmpty();
    }

    @Test
    @DisplayName("A booking is a request at the doctor's fee, and the slot is gone for everyone else")
    void books() {
        ready();
        SlotDto slot = nextSlot();
        AppointmentDto booked = service.book(society, resident, at(doctorId, slot));

        assertThat(booked.getStatus()).isEqualTo(AppointmentStatus.REQUESTED);
        assertThat(booked.getConsultationFee()).isEqualByComparingTo("500");
        assertThat(booked.getDoctorName()).isEqualTo("Dr. Rao");
        assertThat(booked.getPatientName()).isEqualTo("resident");
        org.mockito.Mockito.verify(push).send(org.mockito.ArgumentMatchers.eq(doctorLogin.getId()), org.mockito.ArgumentMatchers.eq("healthpro"),
                org.mockito.ArgumentMatchers.eq("New appointment request"), org.mockito.ArgumentMatchers.startsWith("resident, "), org.mockito.ArgumentMatchers.any());
        assertThat(nextSlot()).isNotEqualTo(slot);
        assertThatThrownBy(() -> service.book(society, neighbour, at(doctorId, slot))).isInstanceOf(IllegalStateException.class);

        health.cancelAppointment(society, resident.getId(), false, booked.getAppointmentUuid(), "Feeling better");
        assertThat(service.book(society, neighbour, at(doctorId, slot)).getPatientName()).isEqualTo("neighbour");
    }

    @Test
    @DisplayName("Times outside the hours, other kinds of visit, other societies and other people's family are refused")
    void refusesBadBookings() {
        ready();
        SlotDto slot = nextSlot();
        assertThatThrownBy(() -> service.book(society, resident, at(doctorId, new SlotDto(slot.date(), LocalTime.of(13, 0), null))))
                .isInstanceOf(IllegalStateException.class);
        BookAppointmentRequest video = at(doctorId, slot);
        video.setMode(ConsultationMode.VIDEO);
        assertThatThrownBy(() -> service.book(society, resident, video)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.book(otherSociety, resident, at(doctorId, slot))).isInstanceOf(IllegalArgumentException.class);

        UUID child = health.addFamilyMember(society, neighbour.getId(),
                new AddPatientRequest("Maya", FamilyRelationship.CHILD, null, null, null)).getPatientUuid();
        BookAppointmentRequest forChild = at(doctorId, slot);
        forChild.setPatientId(child);
        assertThatThrownBy(() -> service.book(society, resident, forChild)).isInstanceOf(AccessDeniedException.class);
        assertThat(service.book(society, neighbour, forChild).getPatientName()).isEqualTo("Maya");
    }

    @Test
    @DisplayName("Only the doctor confirms and completes, in order, and not before it starts")
    void doctorHandlesIt() {
        ready();
        UUID id = service.book(society, resident, at(doctorId, nextSlot())).getAppointmentUuid();
        assertThat(service.getMyPatients(society, doctorLogin.getId())).extracting(AppointmentDto::getAppointmentUuid).containsExactly(id);
        assertThat(service.getMyPatients(society, resident.getId())).isEmpty();
        assertThat(service.getMyPatients(otherSociety, doctorLogin.getId())).isEmpty();
        for (AppUser outsider : List.of(resident, neighbour)) {
            assertThatThrownBy(() -> service.updateStatus(society, outsider.getId(), id, AppointmentStatus.CONFIRMED, null))
                    .isInstanceOf(AccessDeniedException.class);
        }
        assertThatThrownBy(() -> service.updateStatus(society, doctorLogin.getId(), id, AppointmentStatus.COMPLETED, null))
                .isInstanceOf(IllegalStateException.class);
        assertThat(service.updateStatus(society, doctorLogin.getId(), id, AppointmentStatus.CONFIRMED, null).getStatus())
                .isEqualTo(AppointmentStatus.CONFIRMED);
        org.mockito.Mockito.verify(push).send(org.mockito.ArgumentMatchers.eq(resident.getId()), org.mockito.ArgumentMatchers.eq("community"),
                org.mockito.ArgumentMatchers.eq("Appointment confirmed"), org.mockito.ArgumentMatchers.startsWith("Dr. Rao, "),
                org.mockito.ArgumentMatchers.eq(java.util.Map.of("type", "HEALTH_APPOINTMENT", "appointmentId", id.toString())));
        assertThatThrownBy(() -> service.updateStatus(society, doctorLogin.getId(), id, AppointmentStatus.COMPLETED, null))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("not started");

        HealthAppointment stored = appointments.findByAppointmentUuid(id).orElseThrow();
        stored.setSlotDate(LocalDate.now().minusDays(1));
        assertThat(service.updateStatus(society, doctorLogin.getId(), id, AppointmentStatus.COMPLETED, null).getStatus())
                .isEqualTo(AppointmentStatus.COMPLETED);
        assertThat(service.getDoctors(society).get(0).getVerifiedCommunityConsultations()).isEqualTo(1);
        assertThatThrownBy(() -> health.cancelAppointment(society, resident.getId(), false, id, "late"))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("Admins manage only their own society's doctors, with sensible hours and one login each")
    void adminSetup() {
        assertThatThrownBy(() -> service.setVerified(otherSociety, doctorId, true)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.linkAccount(society, doctorId, "9111111111")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.setHours(society, doctorId, hours(LocalTime.NOON, LocalTime.of(9, 0))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.setHours(society, doctorId, hours(null, null))).isInstanceOf(IllegalArgumentException.class);
        assertThat(service.linkAccount(society, doctorId, "9000000013").accountName()).isEqualTo("doctor");
        assertThat(service.setHours(society, doctorId, hours(LocalTime.of(9, 0), LocalTime.NOON)).hours()).hasSize(7);

        Long second = service.addDoctor(society, new AddDoctorRequest("Dr. Iyer", "9000000014", "general physician", null, null,
                "KMC-2", "Karnataka Medical Council", "Iyer Clinic", "4 Main Road", BigDecimal.ZERO)).id();
        assertThatThrownBy(() -> service.linkAccount(society, second, "9000000013")).isInstanceOf(IllegalStateException.class);
        assertThat(service.getDoctorsForAdmin(society)).hasSize(2);
        assertThat(service.getDoctorsForAdmin(otherSociety)).isEmpty();
    }

    private void paid(UUID appointment, long paymentOrderId) {
        HealthAppointment row = appointments.findByAppointmentUuid(appointment).orElseThrow();
        row.setPaymentStatus(com.manacommunity.api.booking.entity.enums.PaymentStatus.PAID);
        row.setPaymentOrderId(paymentOrderId);
        appointments.saveAndFlush(row);
    }

    private com.manacommunity.api.booking.entity.enums.PaymentStatus paymentOf(UUID appointment) {
        return appointments.findByAppointmentUuid(appointment).orElseThrow().getPaymentStatus();
    }

    private static BigDecimal fee() {
        return org.mockito.ArgumentMatchers.argThat(amount -> amount != null && amount.compareTo(new BigDecimal("500")) == 0);
    }

    @Test
    @DisplayName("Cancelling a paid appointment starts its refund; an unpaid one refunds nothing; a refund that cannot start stops the cancel")
    void refundsPaidCancellations() {
        ready();
        AppointmentDto byDoctor = service.book(society, resident, at(doctorId, nextSlot()));
        paid(byDoctor.getAppointmentUuid(), 71L);
        service.updateStatus(society, doctorLogin.getId(), byDoctor.getAppointmentUuid(), AppointmentStatus.CANCELLED, null);
        org.mockito.Mockito.verify(payments).initiateRefund(org.mockito.ArgumentMatchers.eq(71L), fee());
        assertThat(paymentOf(byDoctor.getAppointmentUuid())).isEqualTo(com.manacommunity.api.booking.entity.enums.PaymentStatus.REFUND_PENDING);

        AppointmentDto byResident = service.book(society, resident, at(doctorId, nextSlot()));
        paid(byResident.getAppointmentUuid(), 72L);
        health.cancelAppointment(society, resident.getId(), false, byResident.getAppointmentUuid(), "Feeling better");
        org.mockito.Mockito.verify(payments).initiateRefund(org.mockito.ArgumentMatchers.eq(72L), fee());
        assertThat(paymentOf(byResident.getAppointmentUuid())).isEqualTo(com.manacommunity.api.booking.entity.enums.PaymentStatus.REFUND_PENDING);

        AppointmentDto unpaid = service.book(society, resident, at(doctorId, nextSlot()));
        health.cancelAppointment(society, resident.getId(), false, unpaid.getAppointmentUuid(), "Changed plans");
        org.mockito.Mockito.verifyNoMoreInteractions(payments);

        AppointmentDto stuck = service.book(society, resident, at(doctorId, nextSlot()));
        paid(stuck.getAppointmentUuid(), 74L);
        org.mockito.Mockito.when(payments.initiateRefund(org.mockito.ArgumentMatchers.eq(74L), org.mockito.ArgumentMatchers.any()))
                .thenThrow(new IllegalStateException("Illegal payment transition"));
        assertThatThrownBy(() -> health.cancelAppointment(society, resident.getId(), false, stuck.getAppointmentUuid(), "Changed plans"))
                .isInstanceOf(IllegalStateException.class);
        HealthAppointment kept = appointments.findByAppointmentUuid(stuck.getAppointmentUuid()).orElseThrow();
        assertThat(kept.getStatus()).isEqualTo(AppointmentStatus.REQUESTED);
        assertThat(kept.getPaymentStatus()).isEqualTo(com.manacommunity.api.booking.entity.enums.PaymentStatus.PAID);
    }
}
