package com.manacommunity.api.health.service;

import com.manacommunity.api.health.dto.HealthDoctorAdminDtos.AddDoctorRequest;
import com.manacommunity.api.health.dto.HealthDoctorAdminDtos.DoctorAdminView;
import com.manacommunity.api.health.dto.HealthDoctorAdminDtos.DoctorHoursRequest;
import com.manacommunity.api.health.dto.HealthDoctorAdminDtos.HoursView;
import com.manacommunity.api.health.dto.HealthDtos.AppointmentDto;
import com.manacommunity.api.health.dto.HealthDtos.BookAppointmentRequest;
import com.manacommunity.api.health.dto.HealthDtos.DoctorDto;
import com.manacommunity.api.health.dto.HealthDtos.SlotDto;
import com.manacommunity.api.health.entity.*;
import com.manacommunity.api.health.enums.HealthEnums.AppointmentStatus;
import com.manacommunity.api.health.enums.HealthEnums.ConsultationMode;
import com.manacommunity.api.health.enums.HealthEnums.FamilyRelationship;
import com.manacommunity.api.health.enums.HealthEnums.ProviderCategory;
import com.manacommunity.api.health.enums.HealthEnums.VerificationStatus;
import com.manacommunity.api.health.repository.*;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.platform.privacy.HealthDataAccess;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.*;
import java.util.stream.Collectors;

/** Doctors a society has set up, the slots they offer, and the appointments they handle. */
@Service
@RequiredArgsConstructor
@Transactional
public class HealthDoctorService {

    private static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");
    private static final int BOOKING_DAYS = 7;
    private static final Set<AppointmentStatus> OPEN = EnumSet.of(AppointmentStatus.REQUESTED, AppointmentStatus.CONFIRMED);

    private final HealthProviderRepository providers;
    private final HealthDoctorRepository doctors;
    private final HealthSpecialtyRepository specialties;
    private final HealthClinicRepository clinics;
    private final HealthQualificationRepository qualifications;
    private final HealthRegistrationRepository registrations;
    private final HealthAvailabilityRepository availability;
    private final HealthAppointmentRepository appointments;
    private final HealthPatientRepository patients;
    private final AppUserRepository users;
    private final com.manacommunity.api.notification.AppPush push;
    private final HealthAppointmentRefund refunds;

    // ── Residents ─────────────────────────────────────────────────────────────

    /** Doctors whose registration the society has checked. */
    @Transactional(readOnly = true)
    public List<DoctorDto> getDoctors(Long communityId) {
        return providers.findByTenantIdAndIsActiveTrue(communityId).stream()
                .filter(provider -> Boolean.TRUE.equals(provider.getIsVerified()))
                .flatMap(provider -> doctors.findByProviderId(provider.getId()).stream().map(doctor -> toDto(provider, doctor)))
                .toList();
    }

    /** Asks for a slot. The doctor then confirms it. The fee and the end time are the doctor's, never the caller's. */
    public AppointmentDto book(Long communityId, AppUser user, BookAppointmentRequest request) {
        HealthDoctor doctor = doctors.findForBooking(request.getDoctorId())
                .filter(d -> isBookable(d, communityId))
                .orElseThrow(() -> new IllegalArgumentException("This doctor is not taking bookings here."));
        ConsultationMode mode = request.getMode() == null ? ConsultationMode.IN_PERSON : request.getMode();
        if (!modes(doctor).contains(mode)) {
            throw new IllegalArgumentException("This doctor does not offer that kind of visit.");
        }
        SlotDto slot = freeSlots(doctor).stream()
                .filter(s -> s.date().equals(request.getSlotDate()) && s.startTime().equals(request.getSlotStartTime()))
                .findFirst().orElseThrow(() -> new IllegalStateException("That time is no longer free. Choose another."));
        HealthPatient patient = patientFor(communityId, user, request.getPatientId());

        HealthAppointment saved = appointments.save(HealthAppointment.builder()
                .tenantId(communityId).bookedByUserId(user.getId())
                .doctorId(doctor.getId()).doctor(doctor)
                .patientId(patient.getPatientUuid()).patientName(patient.getFullName())
                .slotDate(slot.date()).slotStartTime(slot.startTime()).slotEndTime(slot.endTime())
                .mode(mode).consultationFee(doctor.getConsultationFee())
                .status(AppointmentStatus.REQUESTED)
                .symptomsSummary(request.getSymptomsSummary())
                .build());
        push.send(doctor.getAppUserId(), "healthpro", "New appointment request",
                patient.getFullName() + ", " + when(saved), Map.of("type", "HEALTH_APPOINTMENT_REQUEST"));
        return HealthDomainService.mapToAppointmentDto(saved);
    }

    static String when(HealthAppointment appointment) {
        return appointment.getSlotDate() + " at " + appointment.getSlotStartTime();
    }

    private HealthPatient patientFor(Long communityId, AppUser user, UUID patientId) {
        List<HealthPatient> family = patients.findByTenantIdAndResidentUserIdAndIsActiveTrue(communityId, user.getId());
        if (patientId != null) {
            return family.stream().filter(p -> patientId.equals(p.getPatientUuid())).findFirst()
                    .orElseThrow(() -> new AccessDeniedException("Not your family member"));
        }
        return family.stream().filter(p -> p.getRelationship() == FamilyRelationship.SELF).findFirst()
                .orElseGet(() -> patients.save(HealthPatient.builder()
                        .tenantId(communityId).residentUserId(user.getId())
                        .fullName(user.getFullName() == null ? "Resident" : user.getFullName())
                        .relationship(FamilyRelationship.SELF).build()));
    }

    private static boolean isBookable(HealthDoctor doctor, Long communityId) {
        HealthProvider provider = doctor.getProvider();
        return provider != null && communityId.equals(provider.getTenantId())
                && Boolean.TRUE.equals(provider.getIsActive()) && Boolean.TRUE.equals(provider.getIsVerified());
    }

    private List<SlotDto> freeSlots(HealthDoctor doctor) {
        LocalDateTime now = LocalDateTime.now(ZONE);
        LocalDate today = now.toLocalDate();
        Set<LocalDateTime> taken = appointments
                .findByDoctorIdAndSlotDateBetween(doctor.getId(), today, today.plusDays(BOOKING_DAYS)).stream()
                .filter(a -> a.getStatus() != AppointmentStatus.CANCELLED)
                .map(a -> a.getSlotDate().atTime(a.getSlotStartTime())).collect(Collectors.toSet());
        Map<Integer, List<HealthAvailability>> byDay = availability.findByDoctorIdAndIsActiveTrue(doctor.getId()).stream()
                .collect(Collectors.groupingBy(HealthAvailability::getDayOfWeek));
        List<SlotDto> slots = new ArrayList<>();
        for (int i = 0; i < BOOKING_DAYS; i++) {
            LocalDate day = today.plusDays(i);
            for (HealthAvailability hours : byDay.getOrDefault(day.getDayOfWeek().getValue(), List.of())) {
                addSlots(slots, day, hours.getMorningStartTime(), hours.getMorningEndTime(), hours.getSlotDurationMinutes());
                addSlots(slots, day, hours.getEveningStartTime(), hours.getEveningEndTime(), hours.getSlotDurationMinutes());
            }
        }
        slots.removeIf(s -> !s.date().atTime(s.startTime()).isAfter(now) || taken.contains(s.date().atTime(s.startTime())));
        return slots;
    }

    private static void addSlots(List<SlotDto> slots, LocalDate day, LocalTime from, LocalTime to, int minutes) {
        if (from == null || to == null || minutes <= 0) {
            return;
        }
        LocalTime start = from;
        LocalTime end = start.plusMinutes(minutes);
        // end before start means it ran past midnight
        while (end.isAfter(start) && !end.isAfter(to)) {
            slots.add(new SlotDto(day, start, end));
            start = end;
            end = start.plusMinutes(minutes);
        }
    }

    private static List<ConsultationMode> modes(HealthDoctor doctor) {
        List<ConsultationMode> modes = new ArrayList<>();
        if (Boolean.TRUE.equals(doctor.getAllowsInPerson())) modes.add(ConsultationMode.IN_PERSON);
        if (Boolean.TRUE.equals(doctor.getAllowsVideo())) modes.add(ConsultationMode.VIDEO);
        if (Boolean.TRUE.equals(doctor.getAllowsPhone())) modes.add(ConsultationMode.PHONE);
        if (Boolean.TRUE.equals(doctor.getAllowsHomeVisit())) modes.add(ConsultationMode.HOME_VISIT);
        return modes;
    }

    private DoctorDto toDto(HealthProvider provider, HealthDoctor doctor) {
        Optional<HealthClinic> clinic = clinics.findByProviderId(provider.getId()).stream().findFirst();
        Optional<HealthRegistration> registration = registrations.findByDoctorId(doctor.getId()).stream().findFirst();
        return DoctorDto.builder()
                .id(doctor.getId()).name(provider.getName()).phone(provider.getPrimaryPhone())
                .specialty(specialtyName(doctor))
                .qualifications(qualifications.findByDoctorId(doctor.getId()).stream().map(HealthQualification::getDegreeName).toList())
                .experienceYears(doctor.getExperienceYears()).consultationFee(doctor.getConsultationFee())
                .verifiedBadge(provider.getIsVerified())
                .registrationNumber(registration.map(HealthRegistration::getRegistrationNumber).orElse(null))
                .medicalCouncil(registration.map(HealthRegistration::getCouncilName).orElse(null))
                .clinicName(clinic.map(HealthClinic::getClinicName).orElse(null))
                .clinicAddress(clinic.map(HealthClinic::getAddressLine1).orElse(null))
                .verifiedCommunityConsultations(provider.getCommunityConsultationsCount())
                .consultationModes(modes(doctor)).slots(freeSlots(doctor))
                .build();
    }

    private static String specialtyName(HealthDoctor doctor) {
        return doctor.getPrimarySpecialty() == null ? null : doctor.getPrimarySpecialty().getDisplayName();
    }

    // ── The doctor ────────────────────────────────────────────────────────────

    /** Appointments for the doctor this login is linked to, from a week ago onwards. Empty for anyone else. */
    @HealthDataAccess(recordType = "APPOINTMENT", purpose = "DOCTOR_VIEW")
    @Transactional(readOnly = true)
    public List<AppointmentDto> getMyPatients(Long communityId, Long userId) {
        return doctors.findByAppUserId(userId)
                .map(doctor -> appointments.findByTenantIdAndDoctorIdAndSlotDateGreaterThanEqualOrderBySlotDateAscSlotStartTimeAsc(
                        communityId, doctor.getId(), LocalDate.now(ZONE).minusDays(7)))
                .orElse(List.of()).stream()
                .map(HealthDomainService::mapToAppointmentDto).toList();
    }

    /** Only the appointment's own doctor may confirm, complete, decline or mark it missed. */
    public AppointmentDto updateStatus(Long communityId, Long userId, UUID appointmentId, AppointmentStatus next, String reason) {
        HealthAppointment appointment = appointments.findByAppointmentUuid(appointmentId)
                .filter(a -> communityId.equals(a.getTenantId()))
                .filter(a -> a.getDoctor() != null && userId.equals(a.getDoctor().getAppUserId()))
                .orElseThrow(() -> new AccessDeniedException("Not this doctor's appointment"));
        AppointmentStatus current = appointment.getStatus();
        boolean allowed = switch (next) {
            case CONFIRMED -> current == AppointmentStatus.REQUESTED;
            case COMPLETED, NO_SHOW -> current == AppointmentStatus.CONFIRMED;
            case CANCELLED -> OPEN.contains(current);
            default -> false;
        };
        if (!allowed) {
            throw new IllegalStateException("This appointment is " + current.name().toLowerCase(Locale.ROOT).replace('_', ' ')
                    + " and cannot be changed that way.");
        }
        if ((next == AppointmentStatus.COMPLETED || next == AppointmentStatus.NO_SHOW)
                && appointment.getSlotDate().atTime(appointment.getSlotStartTime()).isAfter(LocalDateTime.now(ZONE))) {
            throw new IllegalStateException("This appointment has not started yet.");
        }
        appointment.setStatus(next);
        if (next == AppointmentStatus.CANCELLED) {
            appointment.setCancellationReason(reason == null || reason.isBlank() ? "Cancelled by the doctor" : reason.trim());
            refunds.startIfPaid(appointment); // the resident paid for a visit that will not happen
        }
        if (next == AppointmentStatus.COMPLETED) {
            HealthProvider provider = appointment.getDoctor().getProvider();
            provider.setCommunityConsultationsCount(provider.getCommunityConsultationsCount() + 1);
        }
        HealthAppointment saved = appointments.save(appointment);
        String change = switch (next) {
            case CONFIRMED -> "confirmed";
            case CANCELLED -> "cancelled";
            default -> null; // the patient was there
        };
        if (change != null) {
            push.send(saved.getBookedByUserId(), "community", "Appointment " + change,
                    appointment.getDoctor().getProvider().getName() + ", " + when(saved),
                    Map.of("type", "HEALTH_APPOINTMENT", "appointmentId", saved.getAppointmentUuid().toString()));
        }
        return HealthDomainService.mapToAppointmentDto(saved);
    }

    // ── Society admins ────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<DoctorAdminView> getDoctorsForAdmin(Long communityId) {
        return providers.findByTenantIdAndIsActiveTrue(communityId).stream()
                .flatMap(provider -> doctors.findByProviderId(provider.getId()).stream().map(doctor -> adminView(provider, doctor)))
                .toList();
    }

    /** Adds a doctor residents cannot see until an admin verifies the registration. */
    public DoctorAdminView addDoctor(Long communityId, AddDoctorRequest request) {
        HealthProvider provider = providers.save(HealthProvider.builder()
                .tenantId(communityId).category(ProviderCategory.DOCTOR).name(request.name().trim())
                .primaryPhone(request.phone()).isVerified(false).build());
        HealthSpecialty specialty = specialtyNamed(request.specialty().trim());
        HealthDoctor doctor = doctors.save(HealthDoctor.builder()
                .providerId(provider.getId()).provider(provider)
                .primarySpecialtyId(specialty.getId()).primarySpecialty(specialty)
                .experienceYears(request.experienceYears() == null ? 0 : request.experienceYears())
                .consultationFee(request.consultationFee())
                .allowsVideo(false) // the app has no video calls yet
                .build());
        clinics.save(HealthClinic.builder().providerId(provider.getId())
                .clinicName(request.clinicName().trim()).addressLine1(request.clinicAddress().trim())
                .primaryPhone(request.phone()).isWithinCommunityPremises(false).build());
        registrations.save(HealthRegistration.builder().doctorId(doctor.getId())
                .registrationNumber(request.registrationNumber().trim()).councilName(request.medicalCouncil().trim())
                .status(VerificationStatus.SUBMITTED).build());
        if (request.qualifications() != null) {
            Arrays.stream(request.qualifications().split(",")).map(String::trim).filter(q -> !q.isEmpty())
                    .forEach(q -> qualifications.save(HealthQualification.builder()
                            .doctorId(doctor.getId()).degreeName(q).institutionName("Not recorded").build()));
        }
        return adminView(provider, doctor);
    }

    private HealthSpecialty specialtyNamed(String name) {
        String code = name.toUpperCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", "_");
        return specialties.findByCode(code).orElseGet(() -> specialties.save(
                HealthSpecialty.builder().code(code).displayName(name).category("MEDICAL").build()));
    }

    public DoctorAdminView setVerified(Long communityId, Long doctorId, boolean verified) {
        HealthDoctor doctor = doctorIn(communityId, doctorId);
        doctor.getProvider().setIsVerified(verified);
        registrations.findByDoctorId(doctorId).forEach(registration -> {
            registration.setStatus(verified ? VerificationStatus.VERIFIED : VerificationStatus.UNDER_REVIEW);
            registration.setVerifiedAt(verified ? LocalDateTime.now() : null);
        });
        return adminView(doctor.getProvider(), doctor);
    }

    /** Sends this doctor's appointments to the login with the given phone number, or to nobody if it is blank. */
    public DoctorAdminView linkAccount(Long communityId, Long doctorId, String phone) {
        HealthDoctor doctor = doctorIn(communityId, doctorId);
        if (phone == null || phone.isBlank()) {
            doctor.setAppUserId(null);
        } else {
            AppUser user = users.findByPhone(phone.trim())
                    .filter(u -> u.getCommunity() != null && communityId.equals(u.getCommunity().getId()))
                    .orElseThrow(() -> new IllegalArgumentException("Nobody in this society has an account with that phone number."));
            if (doctors.findByAppUserId(user.getId()).filter(other -> !other.getId().equals(doctorId)).isPresent()) {
                throw new IllegalStateException("That login already belongs to another doctor.");
            }
            doctor.setAppUserId(user.getId());
        }
        return adminView(doctor.getProvider(), doctor);
    }

    public DoctorAdminView setHours(Long communityId, Long doctorId, DoctorHoursRequest request) {
        HealthDoctor doctor = doctorIn(communityId, doctorId);
        boolean morning = isRange(request.morningStart(), request.morningEnd());
        boolean evening = isRange(request.eveningStart(), request.eveningEnd());
        if (!morning && !evening) {
            throw new IllegalArgumentException("Enter morning or evening hours.");
        }
        if (morning && evening && request.eveningStart().isBefore(request.morningEnd())) {
            throw new IllegalArgumentException("Evening hours must start after morning hours end.");
        }
        availability.deleteByDoctorId(doctorId);
        availability.saveAll(request.days().stream().map(day -> HealthAvailability.builder()
                .doctorId(doctorId).dayOfWeek(day)
                .morningStartTime(request.morningStart()).morningEndTime(request.morningEnd())
                .eveningStartTime(request.eveningStart()).eveningEndTime(request.eveningEnd())
                .slotDurationMinutes(request.slotMinutes()).build()).toList());
        return adminView(doctor.getProvider(), doctor);
    }

    private static boolean isRange(LocalTime from, LocalTime to) {
        if (from == null && to == null) {
            return false;
        }
        if (from == null || to == null || !from.isBefore(to)) {
            throw new IllegalArgumentException("Each start time needs a later end time.");
        }
        return true;
    }

    private HealthDoctor doctorIn(Long communityId, Long doctorId) {
        return doctors.findById(doctorId)
                .filter(d -> d.getProvider() != null && communityId.equals(d.getProvider().getTenantId()))
                .orElseThrow(() -> new IllegalArgumentException("Doctor not found."));
    }

    private DoctorAdminView adminView(HealthProvider provider, HealthDoctor doctor) {
        Optional<HealthRegistration> registration = registrations.findByDoctorId(doctor.getId()).stream().findFirst();
        return new DoctorAdminView(doctor.getId(), provider.getName(), provider.getPrimaryPhone(), specialtyName(doctor),
                registration.map(HealthRegistration::getRegistrationNumber).orElse(null),
                registration.map(HealthRegistration::getCouncilName).orElse(null),
                doctor.getConsultationFee(), Boolean.TRUE.equals(provider.getIsVerified()),
                doctor.getAppUserId() == null ? null
                        : users.findById(doctor.getAppUserId()).map(u -> Objects.toString(u.getFullName(), "")).orElse(null),
                availability.findByDoctorIdAndIsActiveTrue(doctor.getId()).stream()
                        .sorted(Comparator.comparing(HealthAvailability::getDayOfWeek))
                        .map(a -> new HoursView(a.getDayOfWeek(), a.getMorningStartTime(), a.getMorningEndTime(),
                                a.getEveningStartTime(), a.getEveningEndTime(), a.getSlotDurationMinutes())).toList());
    }
}
