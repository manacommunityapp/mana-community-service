package com.manacommunity.api.health.service;

import com.manacommunity.api.emergency.service.MedicalRequestAlert;
import com.manacommunity.api.health.dto.HealthDtos.*;
import com.manacommunity.api.health.entity.*;
import com.manacommunity.api.health.enums.HealthEnums.*;
import com.manacommunity.api.health.repository.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;
import java.util.stream.Collectors;

@Service
@Transactional
public class HealthDomainService {

    private static final int MAX_MEDICINES = 20;

    private final HealthProviderRepository providerRepository;
    private final HealthDoctorRepository doctorRepository;
    private final HealthSpecialtyRepository specialtyRepository;
    private final HealthClinicRepository clinicRepository;
    private final HealthQualificationRepository qualificationRepository;
    private final HealthRegistrationRepository registrationRepository;
    private final HealthAppointmentRepository appointmentRepository;
    private final HealthPatientRepository patientRepository;
    private final HealthPatientConsentRepository consentRepository;
    private final HealthMedicalRecordRepository medicalRecordRepository;
    private final HealthCampRepository campRepository;
    private final HealthCampRegistrationRepository campRegistrationRepository;
    private final HealthBenefitUsageRepository benefitUsageRepository;
    private final HealthCareJourneyRepository careJourneyRepository;
    private final HealthLabHomeCollectionRepository labHomeCollectionRepository;
    private final HealthMedicineOrderRepository medicineOrderRepository;
    private final HealthAmbulanceBookingRepository ambulanceBookingRepository;
    private final HealthEmergencyCallbackRepository emergencyCallbackRepository;
    private final HealthIpdAdmissionRepository ipdAdmissionRepository;
    private final MedicalRequestAlert staffAlert;

    /** Optional so the many hand-built test instances keep working. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.notification.AppPush push;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private HealthAppointmentRefund refunds;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private HealthLabPackageRepository labPackageRepository;

    public HealthDomainService(
            HealthProviderRepository providerRepository,
            HealthDoctorRepository doctorRepository,
            HealthSpecialtyRepository specialtyRepository,
            HealthClinicRepository clinicRepository,
            HealthQualificationRepository qualificationRepository,
            HealthRegistrationRepository registrationRepository,
            HealthAppointmentRepository appointmentRepository,
            HealthPatientRepository patientRepository,
            HealthPatientConsentRepository consentRepository,
            HealthMedicalRecordRepository medicalRecordRepository,
            HealthCampRepository campRepository,
            HealthCampRegistrationRepository campRegistrationRepository,
            HealthBenefitUsageRepository benefitUsageRepository,
            HealthCareJourneyRepository careJourneyRepository,
            HealthLabHomeCollectionRepository labHomeCollectionRepository,
            HealthMedicineOrderRepository medicineOrderRepository,
            HealthAmbulanceBookingRepository ambulanceBookingRepository,
            HealthEmergencyCallbackRepository emergencyCallbackRepository,
            HealthIpdAdmissionRepository ipdAdmissionRepository,
            MedicalRequestAlert staffAlert) {
        this.providerRepository = providerRepository;
        this.doctorRepository = doctorRepository;
        this.specialtyRepository = specialtyRepository;
        this.clinicRepository = clinicRepository;
        this.qualificationRepository = qualificationRepository;
        this.registrationRepository = registrationRepository;
        this.appointmentRepository = appointmentRepository;
        this.patientRepository = patientRepository;
        this.consentRepository = consentRepository;
        this.medicalRecordRepository = medicalRecordRepository;
        this.campRepository = campRepository;
        this.campRegistrationRepository = campRegistrationRepository;
        this.benefitUsageRepository = benefitUsageRepository;
        this.careJourneyRepository = careJourneyRepository;
        this.labHomeCollectionRepository = labHomeCollectionRepository;
        this.medicineOrderRepository = medicineOrderRepository;
        this.ambulanceBookingRepository = ambulanceBookingRepository;
        this.emergencyCallbackRepository = emergencyCallbackRepository;
        this.ipdAdmissionRepository = ipdAdmissionRepository;
        this.staffAlert = staffAlert;
    }

    @Transactional(readOnly = true)
    public List<ProviderSummaryDto> getProviders(Long tenantId, ProviderCategory category) {
        List<HealthProvider> providers = (category != null)
                ? providerRepository.findByTenantIdAndCategoryAndIsActiveTrue(tenantId, category)
                : providerRepository.findByTenantIdAndIsActiveTrue(tenantId);

        return providers.stream().map(this::mapToSummary).collect(Collectors.toList());
    }

    private ProviderSummaryDto mapToSummary(HealthProvider p) {
        ProviderSummaryDto dto = ProviderSummaryDto.builder()
                .id(p.getId())
                .providerUuid(p.getProviderUuid())
                .category(p.getCategory())
                .name(p.getName())
                .primaryPhone(p.getPrimaryPhone())
                .emergencyPhone(p.getEmergencyPhone())
                .email(p.getOfficialEmail())
                .bioSummary(p.getBioSummary())
                .trustScore(p.getTrustScore())
                .consultationsCount(p.getCommunityConsultationsCount())
                .isVerified(p.getIsVerified())
                .build();

        Optional<HealthDoctor> docOpt = doctorRepository.findByProviderId(p.getId());
        if (docOpt.isPresent()) {
            HealthDoctor doc = docOpt.get();
            dto.setConsultationFee(doc.getConsultationFee());
            if (doc.getPrimarySpecialty() != null) {
                dto.setSpecialty(doc.getPrimarySpecialty().getDisplayName());
            }
            List<HealthQualification> quals = qualificationRepository.findByDoctorId(doc.getId());
            dto.setQualifications(quals.stream().map(HealthQualification::getDegreeName).collect(Collectors.toList()));
            List<HealthRegistration> regs = registrationRepository.findByDoctorId(doc.getId());
            if (!regs.isEmpty()) {
                dto.setRegistrationNumber(regs.get(0).getRegistrationNumber());
                dto.setMedicalCouncil(regs.get(0).getCouncilName());
            }
        }

        List<HealthClinic> clinics = clinicRepository.findByProviderId(p.getId());
        if (!clinics.isEmpty()) {
            HealthClinic c = clinics.get(0);
            dto.setClinicName(c.getClinicName());
            dto.setClinicAddress(c.getAddressLine1());
            if (c.getAddressLine1() != null && !c.getAddressLine1().isBlank()) {
                dto.setMapsUrl("https://maps.google.com/?q=" + c.getAddressLine1().replace(" ", "+"));
            }
        }

        List<String> accreds = new ArrayList<>();
        if (p.getCategory() == ProviderCategory.DIAGNOSTIC_CENTER) {
            accreds.add("NABL");
            accreds.add("ISO 15189");
        } else if (p.getCategory() == ProviderCategory.CLINIC || p.getCategory() == ProviderCategory.DOCTOR || p.getCategory() == ProviderCategory.PHYSIOTHERAPIST || p.getCategory() == ProviderCategory.FITNESS_TRAINER) {
            if (Boolean.TRUE.equals(p.getIsVerified())) accreds.add("Community Verified");
        } else if (p.getCategory() == ProviderCategory.PHARMACY) {
            accreds.add("Licensed Pharmacy");
        }
        dto.setAccreditations(accreds.isEmpty() ? null : accreds);

        return dto;
    }

    @Transactional(readOnly = true)
    public List<AppointmentDto> getMyAppointments(Long tenantId, Long userId) {
        return appointmentRepository.findByTenantIdAndBookedByUserIdOrderBySlotDateDescSlotStartTimeDesc(tenantId, userId)
                .stream()
                .map(HealthDomainService::mapToAppointmentDto)
                .collect(Collectors.toList());
    }

    public void cancelAppointment(Long tenantId, UUID apptUuid, String reason) {
        cancelAppointment(tenantId, null, true, apptUuid, reason);
    }

    public void cancelAppointment(Long tenantId, Long callerUserId, boolean isAdmin, UUID apptUuid, String reason) {
        HealthAppointment appt = appointmentRepository.findByAppointmentUuid(apptUuid)
                .orElseThrow(() -> new IllegalArgumentException("Appointment not found"));
        if (tenantId != null && !tenantId.equals(appt.getTenantId())) {
            throw new org.springframework.security.access.AccessDeniedException("Appointment belongs to another community");
        }
        if (!isAdmin && (callerUserId == null || !callerUserId.equals(appt.getBookedByUserId()))) {
            throw new org.springframework.security.access.AccessDeniedException("Cannot cancel another resident's appointment");
        }
        if (appt.getStatus() != AppointmentStatus.REQUESTED && appt.getStatus() != AppointmentStatus.CONFIRMED) {
            throw new IllegalStateException("This appointment is already finished or cancelled.");
        }
        if (refunds != null) {
            refunds.startIfPaid(appt); // before cancelling: a paid appointment is never cancelled without its refund
        } else if (appt.getPaymentStatus() == com.manacommunity.api.booking.entity.enums.PaymentStatus.PAID) {
            throw new IllegalStateException("Refunds are not available right now, so this paid appointment cannot be cancelled yet.");
        }
        appt.setStatus(AppointmentStatus.CANCELLED);
        appt.setCancellationReason(reason);
        appointmentRepository.save(appt);
        if (push != null && appt.getDoctor() != null) {
            push.send(appt.getDoctor().getAppUserId(), "healthpro", "Appointment cancelled",
                    appt.getPatientName() + ", " + HealthDoctorService.when(appt), Map.of("type", "HEALTH_APPOINTMENT_REQUEST"));
        }
    }

    static AppointmentDto mapToAppointmentDto(HealthAppointment a) {
        HealthDoctor doctor = a.getDoctor();
        return AppointmentDto.builder()
                .patientUserId(a.getBookedByUserId()).communityId(a.getTenantId())
                .doctorName(doctor == null || doctor.getProvider() == null ? null : doctor.getProvider().getName())
                .specialty(doctor == null || doctor.getPrimarySpecialty() == null ? null : doctor.getPrimarySpecialty().getDisplayName())
                .cancellationReason(a.getCancellationReason())
                .paymentStatus(a.getPaymentStatus() == null ? null : a.getPaymentStatus().name())
                .id(a.getId())
                .appointmentUuid(a.getAppointmentUuid())
                .doctorId(a.getDoctorId())
                .patientId(a.getPatientId())
                .patientName(a.getPatientName())
                .slotDate(a.getSlotDate())
                .slotStartTime(a.getSlotStartTime())
                .slotEndTime(a.getSlotEndTime())
                .mode(a.getMode())
                .status(a.getStatus())
                .consultationFee(a.getConsultationFee())
                .symptomsSummary(a.getSymptomsSummary())
                .build();
    }

    @Transactional(readOnly = true)
    public List<PatientDto> getFamilyMembers(Long tenantId, Long residentUserId) {
        return patientRepository.findByTenantIdAndResidentUserIdAndIsActiveTrue(tenantId, residentUserId)
                .stream()
                .map(p -> PatientDto.builder()
                        .id(p.getId())
                        .patientUuid(p.getPatientUuid())
                        .fullName(p.getFullName())
                        .relationship(p.getRelationship())
                        .dateOfBirth(p.getDateOfBirth())
                        .gender(p.getGender())
                        .bloodGroup(p.getBloodGroup())
                        .phoneNumber(p.getPhoneNumber())
                        .emergencyContactPhone(p.getEmergencyContactPhone())
                        .build())
                .collect(Collectors.toList());
    }

    public PatientDto addFamilyMember(Long tenantId, Long residentUserId, AddPatientRequest req) {
        if (req.relationship() == FamilyRelationship.SELF) {
            throw new IllegalArgumentException("Choose how this person is related to you.");
        }
        HealthPatient saved = patientRepository.save(HealthPatient.builder()
                .tenantId(tenantId).residentUserId(residentUserId)
                .fullName(req.fullName().trim()).relationship(req.relationship())
                .dateOfBirth(req.dateOfBirth()).gender(req.gender()).bloodGroup(req.bloodGroup())
                .build());
        return PatientDto.builder().id(saved.getId()).patientUuid(saved.getPatientUuid()).fullName(saved.getFullName())
                .relationship(saved.getRelationship()).dateOfBirth(saved.getDateOfBirth())
                .gender(saved.getGender()).bloodGroup(saved.getBloodGroup()).build();
    }

    @Transactional(readOnly = true)
    public List<MedicalRecordDto> getPatientRecords(Long tenantId, UUID patientUuid) {
        return getPatientRecords(tenantId, null, true, patientUuid);
    }

    @Transactional(readOnly = true)
    public List<MedicalRecordDto> getPatientRecords(Long tenantId, Long callerUserId, boolean isAdmin, UUID patientUuid) {
        assertPatientOwnership(tenantId, callerUserId, isAdmin, patientUuid);
        return medicalRecordRepository.findByTenantIdAndPatientIdOrderByRecordDateDesc(tenantId, patientUuid)
                .stream()
                .map(HealthDomainService::mapMedicalRecordDto)
                .collect(Collectors.toList());
    }

    public MedicalRecordDto addPatientRecord(
            Long tenantId, Long callerUserId, boolean isAdmin, CreateMedicalRecordRequest req) {
        assertPatientOwnership(tenantId, callerUserId, isAdmin, req.getPatientId());
        HealthMedicalRecord saved = medicalRecordRepository.save(HealthMedicalRecord.builder()
                .tenantId(tenantId)
                .patientId(req.getPatientId())
                .recordType(req.getRecordType())
                .title(req.getTitle().trim())
                .recordDate(req.getRecordDate() != null ? req.getRecordDate() : LocalDate.now())
                .clinicalNotes(req.getClinicalNotes() != null && !req.getClinicalNotes().isBlank()
                        ? req.getClinicalNotes().trim() : null)
                .documentFileUrl(req.getDocumentFileUrl() != null && !req.getDocumentFileUrl().isBlank()
                        ? req.getDocumentFileUrl().trim() : null)
                .build());
        return mapMedicalRecordDto(saved);
    }

    private static MedicalRecordDto mapMedicalRecordDto(HealthMedicalRecord r) {
        return MedicalRecordDto.builder()
                .id(r.getId())
                .patientId(r.getPatientId())
                .doctorId(r.getDoctorId())
                .recordType(r.getRecordType())
                .title(r.getTitle())
                .recordDate(r.getRecordDate())
                .clinicalNotes(r.getClinicalNotes())
                .documentFileUrl(r.getDocumentFileUrl())
                .build();
    }

    @Transactional(readOnly = true)
    public List<CampDto> getUpcomingCamps(Long tenantId) {
        return campRepository.findByTenantIdAndCampDateGreaterThanEqualOrderByCampDateAsc(tenantId, LocalDate.now())
                .stream()
                .map(c -> CampDto.builder()
                        .id(c.getId())
                        .title(c.getTitle())
                        .category(c.getCategory())
                        .partnerProviderName(c.getPartnerProviderName())
                        .venue(c.getVenue())
                        .campDate(c.getCampDate())
                        .startTime(c.getStartTime())
                        .endTime(c.getEndTime())
                        .maxSlots(c.getMaxSlots())
                        .registeredSlots(c.getRegisteredSlots())
                        .isFree(c.getIsFree())
                        .feeAmount(c.getFeeAmount())
                        .description(c.getDescription())
                        .build())
                .collect(Collectors.toList());
    }

    public HealthCampRegistration registerForCamp(Long campId, Long userId, UUID patientId) {
        HealthCamp camp = campRepository.findById(campId)
                .orElseThrow(() -> new IllegalArgumentException("Health camp not found"));
        camp.setRegisteredSlots(camp.getRegisteredSlots() + 1);
        campRepository.save(camp);

        String token = "CAMP-" + campId + "-" + (camp.getRegisteredSlots());
        HealthCampRegistration reg = HealthCampRegistration.builder()
                .campId(campId)
                .userId(userId)
                .patientId(patientId)
                .tokenNumber(token)
                .build();
        return campRegistrationRepository.save(reg);
    }

    @Transactional(readOnly = true)
    public List<CareJourneyDto> getMyCareJourneys(Long tenantId, Long residentUserId) {
        return careJourneyRepository
                .findByTenantIdAndResidentUserIdOrderByCreatedAtDesc(tenantId, residentUserId)
                .stream().map(this::mapToCareJourneyDto).collect(Collectors.toList());
    }

    public CareJourneyDto advanceCareJourneyStage(Long tenantId, UUID careJourneyUuid, CareJourneyStage newStage) {
        return advanceCareJourneyStage(tenantId, null, true, careJourneyUuid, newStage);
    }

    public CareJourneyDto advanceCareJourneyStage(Long tenantId, Long callerUserId, boolean isAdmin,
                                                    UUID careJourneyUuid, CareJourneyStage newStage) {
        HealthCareJourney journey = careJourneyRepository.findByCareJourneyUuid(careJourneyUuid)
                .orElseThrow(() -> new IllegalArgumentException("Care journey not found"));
        if (tenantId != null && !tenantId.equals(journey.getTenantId())) {
            throw new org.springframework.security.access.AccessDeniedException("Care journey belongs to another community");
        }
        if (!isAdmin && (callerUserId == null || !callerUserId.equals(journey.getResidentUserId()))) {
            throw new org.springframework.security.access.AccessDeniedException("Cannot modify another resident's care journey");
        }
        journey.setCurrentStage(newStage);
        LocalDateTime now = LocalDateTime.now();
        switch (newStage) {
            case CONSULTATION_COMPLETED -> journey.setConsultationCompletedAt(now);
            case PRESCRIPTION_ISSUED -> journey.setPrescriptionIssuedAt(now);
            case LAB_TEST_ORDERED -> journey.setLabTestOrderedAt(now);
            case RESULTS_READY -> journey.setResultsReadyAt(now);
            case FOLLOW_UP_SCHEDULED -> journey.setFollowUpScheduledAt(now);
            default -> { }
        }
        return mapToCareJourneyDto(careJourneyRepository.save(journey));
    }

    private CareJourneyDto mapToCareJourneyDto(HealthCareJourney j) {
        List<CareJourneyStage> allStages = Arrays.asList(CareJourneyStage.values());
        int currentOrdinal = j.getCurrentStage().ordinal();
        List<CareJourneyStepDto> steps = allStages.stream().map(stage -> {
            boolean completed = stage.ordinal() <= currentOrdinal;
            LocalDateTime completedAt = switch (stage) {
                case APPOINTMENT_BOOKED -> j.getAppointmentBookedAt();
                case CONSULTATION_COMPLETED -> j.getConsultationCompletedAt();
                case PRESCRIPTION_ISSUED -> j.getPrescriptionIssuedAt();
                case LAB_TEST_ORDERED -> j.getLabTestOrderedAt();
                case RESULTS_READY -> j.getResultsReadyAt();
                case FOLLOW_UP_SCHEDULED -> j.getFollowUpScheduledAt();
            };
            return CareJourneyStepDto.builder()
                    .stage(stage).label(stage.name().replace("_", " "))
                    .completed(completed).completedAt(completedAt).build();
        }).collect(Collectors.toList());
        return CareJourneyDto.builder()
                .id(j.getId()).careJourneyUuid(j.getCareJourneyUuid())
                .patientId(j.getPatientId()).appointmentUuid(j.getAppointmentUuid())
                .currentStage(j.getCurrentStage()).steps(steps)
                .startedAt(j.getAppointmentBookedAt()).updatedAt(j.getUpdatedAt()).build();
    }

    public LabHomeCollectionDto bookLabHomeCollection(Long tenantId, Long residentUserId,
                                                       LabHomeCollectionBookingRequest req) {
        Long providerId = null;
        Long partnerUserId = null;
        String packageName = req.getPackageId();
        Integer price = null;
        if (labPackageRepository != null) {
            HealthLabPackage pkg = parsePackageId(req.getPackageId())
                    .flatMap(labPackageRepository::findById)
                    .filter(p -> tenantId.equals(p.getTenantId()) && Boolean.TRUE.equals(p.getIsActive()))
                    .orElseThrow(() -> new IllegalArgumentException("This lab package is not available in your society."));
            HealthProvider provider = providerRepository.findById(pkg.getProviderId())
                    .filter(p -> tenantId.equals(p.getTenantId())
                            && p.getCategory() == ProviderCategory.DIAGNOSTIC_CENTER
                            && Boolean.TRUE.equals(p.getIsActive())
                            && Boolean.TRUE.equals(p.getIsVerified()))
                    .orElseThrow(() -> new IllegalArgumentException("No verified lab partner is available for this package."));
            providerId = provider.getId();
            partnerUserId = provider.getAppUserId();
            packageName = pkg.getName();
            price = pkg.getPrice();
        }
        HealthLabHomeCollection booking = HealthLabHomeCollection.builder()
                .tenantId(tenantId).residentUserId(residentUserId)
                .providerId(providerId).price(price)
                .patientId(req.getPatientId()).packageId(req.getPackageId())
                .packageName(packageName).collectionDate(req.getCollectionDate())
                .collectionSlot(req.getCollectionSlot()).address(req.getAddress())
                .specialInstructions(req.getSpecialInstructions())
                .build();
        HealthLabHomeCollection saved = labHomeCollectionRepository.save(booking);
        if (push != null && partnerUserId != null) {
            push.send(partnerUserId, "partner", "New lab sample pickup",
                    packageName + " · " + req.getCollectionDate(),
                    Map.of("type", "HEALTH_LAB_BOOKING", "bookingId", saved.getBookingUuid().toString()));
        }
        return mapToLabCollectionDto(saved);
    }

    private static Optional<Long> parsePackageId(String packageId) {
        if (packageId == null || packageId.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(Long.parseLong(packageId.trim()));
        } catch (NumberFormatException ex) {
            return Optional.empty();
        }
    }

    @Transactional(readOnly = true)
    public List<LabHomeCollectionDto> getMyLabCollections(Long tenantId, Long residentUserId) {
        return labHomeCollectionRepository
                .findByTenantIdAndResidentUserIdOrderByCreatedAtDesc(tenantId, residentUserId)
                .stream().map(this::mapToLabCollectionDto).collect(Collectors.toList());
    }

    private LabHomeCollectionDto mapToLabCollectionDto(HealthLabHomeCollection b) {
        return LabHomeCollectionDto.builder()
                .id(b.getId()).bookingUuid(b.getBookingUuid()).patientId(b.getPatientId())
                .packageName(b.getPackageName()).price(b.getPrice())
                .collectionDate(b.getCollectionDate()).collectionSlot(b.getCollectionSlot())
                .phlebotomistName(b.getPhlebotomistName()).phlebotomistPhone(b.getPhlebotomistPhone())
                .status(b.getStatus()).reportUrl(b.getReportUrl()).bookedAt(b.getCreatedAt()).build();
    }

    public MedicineOrderDto placeMedicineOrder(Long tenantId, Long residentUserId,
                                                PlaceMedicineOrderRequest req) {
        List<MedicineOrderItemDto> wanted = req.getItems() == null ? List.of() : req.getItems();
        if (wanted.isEmpty() || wanted.size() > MAX_MEDICINES) {
            throw badRequest("Add between 1 and " + MAX_MEDICINES + " medicines.");
        }
        if (wanted.stream().anyMatch(i -> isBlank(i.getMedicineName()) || i.getQuantity() < 1 || i.getQuantity() > 100)) {
            throw badRequest("Give each medicine a name and a quantity from 1 to 100.");
        }
        HealthMedicineOrder order = HealthMedicineOrder.builder()
                .tenantId(tenantId).residentUserId(residentUserId)
                .patientId(req.getPatientId()).deliverySlot(MedicalRequestAlert.cut(req.getDeliverySlot(), 80))
                .deliveryAddress(MedicalRequestAlert.cut(req.getDeliveryAddress(), 500))
                // No pharmacy has priced it, and a price sent by the app is not one.
                .total(null).build();
        order.setItems(wanted.stream().map(i ->
                HealthMedicineOrderItem.builder().order(order)
                        .medicineId(MedicalRequestAlert.cut(i.getMedicineId(), 80))
                        .medicineName(MedicalRequestAlert.cut(i.getMedicineName().trim(), 200))
                        .quantity(i.getQuantity()).build()
        ).collect(Collectors.toList()));
        HealthMedicineOrder saved = medicineOrderRepository.save(order);
        staffAlert.tellOffice(residentUserId, "Medicine request",
                "Medicines: " + saved.getItems().stream().map(i -> i.getMedicineName() + " x " + i.getQuantity())
                        .collect(Collectors.joining(", ")) + "."
                        + part("When", saved.getDeliverySlot()) + part("Deliver to", saved.getDeliveryAddress()));
        return mapToMedicineOrderDto(saved);
    }

    @Transactional(readOnly = true)
    public List<MedicineOrderDto> getMyMedicineOrders(Long tenantId, Long residentUserId) {
        return medicineOrderRepository
                .findByTenantIdAndResidentUserIdOrderByCreatedAtDesc(tenantId, residentUserId)
                .stream().map(this::mapToMedicineOrderDto).collect(Collectors.toList());
    }

    private MedicineOrderDto mapToMedicineOrderDto(HealthMedicineOrder o) {
        List<MedicineOrderItemDto> items = o.getItems() == null ? List.of() :
                o.getItems().stream().map(i -> MedicineOrderItemDto.builder()
                        .medicineId(i.getMedicineId()).medicineName(i.getMedicineName())
                        .quantity(i.getQuantity()).unitPrice(i.getUnitPrice()).build())
                        .collect(Collectors.toList());
        return MedicineOrderDto.builder()
                .id(o.getId()).orderUuid(o.getOrderUuid()).patientId(o.getPatientId())
                .items(items).total(o.getTotal()).deliverySlot(o.getDeliverySlot())
                .status(o.getStatus()).placedAt(o.getCreatedAt()).build();
    }

    public AmbulanceBookingDto bookAmbulance(Long tenantId, Long residentUserId, AmbulanceBookingRequest req) {
        HealthAmbulanceBooking booking = HealthAmbulanceBooking.builder()
                .tenantId(tenantId).residentUserId(residentUserId)
                .patientId(req.getPatientId()).patientName(MedicalRequestAlert.cut(req.getPatientName(), 120))
                .vehicleType(req.getVehicleType() != null ? req.getVehicleType() : AmbulanceVehicleType.BASIC)
                .pickupAddress(MedicalRequestAlert.cut(req.getPickupAddress(), 500))
                .destinationAddress(MedicalRequestAlert.cut(req.getDestinationAddress(), 500))
                .emergencyNote(MedicalRequestAlert.cut(req.getEmergencyNote(), 1000))
                .contactPhone(MedicalRequestAlert.cut(req.getContactPhone(), 20))
                .status(AmbulanceStatus.REQUESTED)
                .build();
        booking = ambulanceBookingRepository.save(booking);
        staffAlert.raise(residentUserId, "health-ambulance:" + booking.getBookingUuid(), booking.getPickupAddress(),
                "AMBULANCE REQUESTED. None has been called yet: phone 108."
                        + part("Patient", req.getPatientName()) + part("Phone", req.getContactPhone())
                        + part("Going to", req.getDestinationAddress()) + part("Details", req.getEmergencyNote()));
        return mapToAmbulanceDto(booking);
    }

    @Transactional(readOnly = true)
    public List<AmbulanceBookingDto> getMyAmbulanceBookings(Long tenantId, Long residentUserId) {
        return ambulanceBookingRepository
                .findByTenantIdAndResidentUserIdOrderByCreatedAtDesc(tenantId, residentUserId)
                .stream().map(this::mapToAmbulanceDto).collect(Collectors.toList());
    }

    private AmbulanceBookingDto mapToAmbulanceDto(HealthAmbulanceBooking b) {
        return AmbulanceBookingDto.builder()
                .id(b.getId()).bookingUuid(b.getBookingUuid()).patientId(b.getPatientId())
                .vehicleType(b.getVehicleType()).status(b.getStatus())
                .pickupAddress(b.getPickupAddress()).destinationAddress(b.getDestinationAddress())
                .driverName(b.getDriverName()).driverPhone(b.getDriverPhone())
                .vehicleNumber(b.getVehicleNumber()).estimatedMinutes(b.getEstimatedMinutes())
                .requestedAt(b.getCreatedAt()).dispatchedAt(b.getDispatchedAt())
                .arrivedAt(b.getArrivedAt()).build();
    }

    public EmergencyCallbackDto requestEmergencyCallback(Long tenantId, Long residentUserId,
                                                          EmergencyCallbackRequest req) {
        HealthEmergencyCallback callback = HealthEmergencyCallback.builder()
                .tenantId(tenantId).residentUserId(residentUserId)
                .callerName(MedicalRequestAlert.cut(req.getCallerName(), 120))
                .callerPhone(MedicalRequestAlert.cut(req.getCallerPhone(), 20))
                .emergencyDescription(MedicalRequestAlert.cut(req.getEmergencyDescription(), 1000))
                .address(MedicalRequestAlert.cut(req.getAddress(), 500))
                .status(EmergencyCallbackStatus.REQUESTED).build();
        callback = emergencyCallbackRepository.save(callback);
        staffAlert.raise(residentUserId, "callback:" + callback.getCallbackUuid(), callback.getAddress(),
                "CALL BACK NOW." + part("Name", req.getCallerName()) + part("Phone", req.getCallerPhone())
                        + part("Details", req.getEmergencyDescription()));
        return mapToCallbackDto(callback);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private static String part(String label, String value) {
        return value == null || value.isBlank() ? "" : " " + label + ": " + value.trim() + ".";
    }

    @Transactional(readOnly = true)
    public List<EmergencyCallbackDto> getMyCallbacks(Long tenantId, Long residentUserId) {
        return emergencyCallbackRepository
                .findByTenantIdAndResidentUserIdOrderByCreatedAtDesc(tenantId, residentUserId)
                .stream().map(this::mapToCallbackDto).collect(Collectors.toList());
    }

    private EmergencyCallbackDto mapToCallbackDto(HealthEmergencyCallback c) {
        return EmergencyCallbackDto.builder()
                .id(c.getId()).callbackUuid(c.getCallbackUuid())
                .callerName(c.getCallerName()).callerPhone(c.getCallerPhone())
                .emergencyDescription(c.getEmergencyDescription())
                .status(c.getStatus()).assignedAgentName(c.getAssignedAgentName())
                .requestedAt(c.getCreatedAt()).resolvedAt(c.getResolvedAt()).build();
    }

    public IpdAdmissionDto bookIpdAdmission(Long tenantId, Long residentUserId, IpdAdmissionRequest req) {
        if (isBlank(req.getPatientName()) || isBlank(req.getHospitalName()) || isBlank(req.getContactPhone())) {
            throw badRequest("Patient name, hospital and contact phone are needed.");
        }
        if (req.getExpectedAdmissionDate() != null
                && req.getExpectedAdmissionDate().isBefore(LocalDate.now(ZoneId.of("Asia/Kolkata")))) {
            throw badRequest("The admission date has already passed.");
        }
        HealthIpdAdmission admission = HealthIpdAdmission.builder()
                .tenantId(tenantId).residentUserId(residentUserId)
                .patientId(req.getPatientId()).patientName(MedicalRequestAlert.cut(req.getPatientName(), 120))
                .hospitalName(MedicalRequestAlert.cut(req.getHospitalName(), 200))
                .department(MedicalRequestAlert.cut(req.getDepartment(), 100))
                .admissionReason(MedicalRequestAlert.cut(req.getAdmissionReason(), 1000))
                .wardType(req.getWardPreference() != null ? req.getWardPreference() : WardType.GENERAL)
                .expectedAdmissionDate(req.getExpectedAdmissionDate())
                .attendingDoctorName(MedicalRequestAlert.cut(req.getAttendingDoctorName(), 120))
                .contactPhone(MedicalRequestAlert.cut(req.getContactPhone(), 20))
                .status(IpdAdmissionStatus.REQUESTED).build();
        admission = ipdAdmissionRepository.save(admission);
        // The reason for admission is left out: the office can help without knowing the illness.
        staffAlert.tellOffice(residentUserId, "Hospital admission help",
                "Help needed with an admission. The hospital has not been contacted yet."
                        + part("Patient", admission.getPatientName()) + part("Hospital", admission.getHospitalName())
                        + part("Department", admission.getDepartment())
                        + part("Ward", admission.getWardType().name().replace('_', ' ').toLowerCase())
                        + part("Date", Objects.toString(admission.getExpectedAdmissionDate(), null))
                        + part("Phone", admission.getContactPhone()));
        return mapToIpdDto(admission);
    }

    @Transactional(readOnly = true)
    public List<IpdAdmissionDto> getMyIpdAdmissions(Long tenantId, Long residentUserId) {
        return ipdAdmissionRepository
                .findByTenantIdAndResidentUserIdOrderByCreatedAtDesc(tenantId, residentUserId)
                .stream().map(this::mapToIpdDto).collect(Collectors.toList());
    }

    private IpdAdmissionDto mapToIpdDto(HealthIpdAdmission a) {
        return IpdAdmissionDto.builder()
                .id(a.getId()).admissionUuid(a.getAdmissionUuid()).patientId(a.getPatientId())
                .patientName(a.getPatientName()).hospitalName(a.getHospitalName())
                .department(a.getDepartment()).admissionReason(a.getAdmissionReason())
                .wardType(a.getWardType()).status(a.getStatus())
                .expectedAdmissionDate(a.getExpectedAdmissionDate())
                .actualAdmissionDate(a.getActualAdmissionDate())
                .dischargeDate(a.getDischargeDate()).bedNumber(a.getBedNumber())
                .attendingDoctorName(a.getAttendingDoctorName()).requestedAt(a.getCreatedAt()).build();
    }

    @Transactional(readOnly = true)
    public BenefitsSummaryDto getBenefitsSummary(Long tenantId, Long residentUserId) {
        HealthBenefitUsage usage = benefitUsageRepository.findByTenantIdAndResidentUserId(tenantId, residentUserId)
                // No record means the society has given this resident no allowance.
                .orElseGet(() -> HealthBenefitUsage.builder()
                        .tenantId(tenantId)
                        .residentUserId(residentUserId)
                        .communityAllowance(BigDecimal.ZERO)
                        .usedAllowance(BigDecimal.ZERO)
                        .cashlessActive(false)
                        .build());

        BigDecimal rem = usage.getCommunityAllowance().subtract(usage.getUsedAllowance());
        return BenefitsSummaryDto.builder()
                .communityAllowance(usage.getCommunityAllowance())
                .usedAllowance(usage.getUsedAllowance())
                .remainingAllowance(rem.compareTo(BigDecimal.ZERO) < 0 ? BigDecimal.ZERO : rem)
                .cashlessActive(usage.getCashlessActive())
                .build();
    }

    private void assertPatientOwnership(Long tenantId, Long callerUserId, boolean isAdmin, UUID patientUuid) {
        if (isAdmin) {
            return;
        }
        HealthPatient patient = patientRepository.findByPatientUuid(patientUuid)
                .orElseThrow(() -> new org.springframework.security.access.AccessDeniedException(
                        "Patient record not accessible"));
        if (tenantId != null && !tenantId.equals(patient.getTenantId())) {
            throw new org.springframework.security.access.AccessDeniedException(
                    "Patient belongs to another community");
        }
        if (callerUserId == null || !callerUserId.equals(patient.getResidentUserId())) {
            throw new org.springframework.security.access.AccessDeniedException(
                    "Cannot access another resident's medical records");
        }
    }

    // ── Reference lists: labels only, no counts, waits or prices ──────────────

    public List<ConditionGroupDto> getConditionGroups(Long tenantId) {
        return List.of(
            ConditionGroupDto.builder().id("cold-fever").group(ConditionGroup.COLD_COUGH_FEVER).label("Cold & Fever").mappedSpecialty("General Medicine").build(),
            ConditionGroupDto.builder().id("skin").group(ConditionGroup.SKIN_HAIR).label("Skin & Hair").mappedSpecialty("Dermatology").build(),
            ConditionGroupDto.builder().id("stomach").group(ConditionGroup.STOMACH_ISSUES).label("Stomach Issues").mappedSpecialty("Gastroenterology").build(),
            ConditionGroupDto.builder().id("back-joint").group(ConditionGroup.BACK_JOINT_PAIN).label("Back & Joints").mappedSpecialty("Orthopedics").build(),
            ConditionGroupDto.builder().id("cardiac").group(ConditionGroup.CARDIAC).label("Heart Issues").mappedSpecialty("Cardiology").build(),
            ConditionGroupDto.builder().id("sexual-health").group(ConditionGroup.SEXUAL_HEALTH).label("Sexual Health").mappedSpecialty("Sexual Health").build(),
            ConditionGroupDto.builder().id("pregnancy").group(ConditionGroup.PREGNANCY).label("Pregnancy").mappedSpecialty("Gynecology").build(),
            ConditionGroupDto.builder().id("conceiving").group(ConditionGroup.CONCEIVING).label("Conceiving").mappedSpecialty("Fertility").build(),
            ConditionGroupDto.builder().id("child").group(ConditionGroup.CHILD_INFANT).label("Child & Infant").mappedSpecialty("Pediatrics").build(),
            ConditionGroupDto.builder().id("lab-report").group(ConditionGroup.LAB_REPORT_ANALYSIS).label("Report Analysis").mappedSpecialty("Lab Report Analysis").build(),
            ConditionGroupDto.builder().id("weight").group(ConditionGroup.WEIGHT_MANAGEMENT).label("Weight Loss").mappedSpecialty("Nutrition").build(),
            ConditionGroupDto.builder().id("not-sure").group(ConditionGroup.NOT_SURE).label("I Don't Know").mappedSpecialty("General Medicine").build()
        );
    }

    public List<LabCategoryDto> getLabCategories(Long tenantId, Long userId) {
        return List.of(
            LabCategoryDto.builder().id("full-body").category(LabCategory.FULL_BODY).label("Full Body").icon("body").build(),
            LabCategoryDto.builder().id("diabetes").category(LabCategory.DIABETES).label("Diabetes").icon("water").build(),
            LabCategoryDto.builder().id("heart").category(LabCategory.HEART).label("Heart").icon("heart").build(),
            LabCategoryDto.builder().id("cancer").category(LabCategory.CANCER).label("Cancer Screening").icon("ribbon").build(),
            LabCategoryDto.builder().id("women").category(LabCategory.WOMEN_HEALTH).label("Women Health").icon("woman").build(),
            LabCategoryDto.builder().id("men").category(LabCategory.MEN_HEALTH).label("Men Health").icon("man").build(),
            LabCategoryDto.builder().id("vitamin").category(LabCategory.VITAMIN).label("Vitamin").icon("sunny").build(),
            LabCategoryDto.builder().id("senior").category(LabCategory.SENIOR_CITIZEN).label("Senior Citizen").icon("people").build(),
            LabCategoryDto.builder().id("kids").category(LabCategory.KIDS).label("Kids").icon("happy").build(),
            LabCategoryDto.builder().id("individual").category(LabCategory.INDIVIDUAL_TEST).label("Individual Tests").icon("flask").build()
        );
    }

    public List<SurgeryConditionShortcutDto> getSurgeryConditionShortcuts(Long tenantId, Long userId) {
        return List.of(
            SurgeryConditionShortcutDto.builder().id("piles").condition(SurgeryCondition.PILES).label("Piles").mappedCategory("General Surgery").icon("medical").color("#DC2626").build(),
            SurgeryConditionShortcutDto.builder().id("kidney-stones").condition(SurgeryCondition.KIDNEY_STONES).label("Kidney Stones").mappedCategory("Urology").icon("water").color("#2563EB").build(),
            SurgeryConditionShortcutDto.builder().id("lipoma").condition(SurgeryCondition.LIPOMA).label("Lipoma").mappedCategory("General Surgery").icon("cut").color("#059669").build(),
            SurgeryConditionShortcutDto.builder().id("gallstones").condition(SurgeryCondition.GALLSTONES).label("Gallstones").mappedCategory("General Surgery").icon("medkit").color("#D97706").build(),
            SurgeryConditionShortcutDto.builder().id("fissure").condition(SurgeryCondition.FISSURE).label("Fissure").mappedCategory("General Surgery").icon("medical").color("#7C3AED").build(),
            SurgeryConditionShortcutDto.builder().id("tkr").condition(SurgeryCondition.KNEE_REPLACEMENT).label("Knee Replacement").mappedCategory("Orthopedics").icon("accessibility").color("#0D9488").build(),
            SurgeryConditionShortcutDto.builder().id("cataract").condition(SurgeryCondition.CATARACT).label("Cataract").mappedCategory("Ophthalmology").icon("eye").color("#6366F1").build(),
            SurgeryConditionShortcutDto.builder().id("hernia").condition(SurgeryCondition.HERNIA).label("Hernia").mappedCategory("General Surgery").icon("body").color("#DB2777").build()
        );
    }
}
