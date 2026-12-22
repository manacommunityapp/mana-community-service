package com.manacommunity.api.health.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Size;
import com.manacommunity.api.health.enums.HealthEnums.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class HealthDtos {

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ProviderSummaryDto {
        private Long id;
        private UUID providerUuid;
        private ProviderCategory category;
        private String name;
        private String specialty;
        private String primaryPhone;
        private String emergencyPhone;
        private String email;
        private String bioSummary;
        private BigDecimal trustScore;
        private Integer consultationsCount;
        private Boolean isVerified;
        private String clinicName;
        private String clinicAddress;
        private BigDecimal consultationFee;
        private List<String> qualifications;
        private String registrationNumber;
        private String medicalCouncil;
        private List<String> accreditations;
        private String mapsUrl;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class BookAppointmentRequest {
        @NotNull(message = "Choose a doctor.")
        private Long doctorId;
        /** A family member, or null when the appointment is for the person booking. */
        private UUID patientId;
        @NotNull(message = "Choose a day.")
        private LocalDate slotDate;
        @NotNull(message = "Choose a time.")
        private LocalTime slotStartTime;
        private ConsultationMode mode;
        @Size(max = 1000, message = "Keep the note under 1,000 characters.")
        private String symptomsSummary;
    }

    public record AddPatientRequest(
            @NotBlank(message = "Enter their full name.") @Size(max = 150) String fullName,
            @NotNull(message = "Choose how they are related to you.") FamilyRelationship relationship,
            @PastOrPresent(message = "Date of birth cannot be in the future.") LocalDate dateOfBirth,
            @Size(max = 20) String gender,
            @Size(max = 10) String bloodGroup) {}

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class AppointmentDto implements com.manacommunity.platform.privacy.PatientRecord {
        /** Whose record this is, for the health access log only. */
        @com.fasterxml.jackson.annotation.JsonIgnore
        private Long patientUserId;
        @com.fasterxml.jackson.annotation.JsonIgnore
        private Long communityId;
        private Long id;
        private UUID appointmentUuid;
        private Long doctorId;
        private String doctorName;
        private String specialty;
        private UUID patientId;
        private String patientName;
        private LocalDate slotDate;
        private LocalTime slotStartTime;
        private LocalTime slotEndTime;
        private ConsultationMode mode;
        private AppointmentStatus status;
        private BigDecimal consultationFee;
        private String symptomsSummary;
        private String cancellationReason;
        private String paymentStatus;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class PatientDto {
        private Long id;
        private UUID patientUuid;
        private String fullName;
        private FamilyRelationship relationship;
        private LocalDate dateOfBirth;
        private String gender;
        private String bloodGroup;
        private String phoneNumber;
        private String emergencyContactPhone;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class MedicalRecordDto {
        private Long id;
        private UUID patientId;
        private Long doctorId;
        private RecordType recordType;
        private String title;
        private LocalDate recordDate;
        private String clinicalNotes;
        private String documentFileUrl;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CreateMedicalRecordRequest {
        @jakarta.validation.constraints.NotNull(message = "Choose a patient.")
        private UUID patientId;
        @jakarta.validation.constraints.NotNull(message = "Choose a record type.")
        private RecordType recordType;
        @jakarta.validation.constraints.NotBlank(message = "Enter a record title.")
        @jakarta.validation.constraints.Size(max = 255)
        private String title;
        private LocalDate recordDate;
        @jakarta.validation.constraints.Size(max = 4000)
        private String clinicalNotes;
        @jakarta.validation.constraints.Size(max = 1000)
        private String documentFileUrl;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CampDto {
        private Long id;
        private String title;
        private CampCategory category;
        private String partnerProviderName;
        private String venue;
        private LocalDate campDate;
        private LocalTime startTime;
        private LocalTime endTime;
        private Integer maxSlots;
        private Integer registeredSlots;
        private Boolean isFree;
        private BigDecimal feeAmount;
        private String description;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class BenefitsSummaryDto {
        private BigDecimal communityAllowance;
        private BigDecimal usedAllowance;
        private BigDecimal remainingAllowance;
        private Boolean cashlessActive;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class CareJourneyStepDto {
        private CareJourneyStage stage;
        private String label;
        private boolean completed;
        private LocalDateTime completedAt;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class CareJourneyDto {
        private Long id;
        private UUID careJourneyUuid;
        private UUID patientId;
        private UUID appointmentUuid;
        private CareJourneyStage currentStage;
        private List<CareJourneyStepDto> steps;
        private LocalDateTime startedAt;
        private LocalDateTime updatedAt;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class LabHomeCollectionBookingRequest {
        private String packageId;
        private UUID patientId;
        private String collectionDate;
        private String collectionSlot;
        private String address;
        private String specialInstructions;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class LabHomeCollectionDto {
        private Long id;
        private UUID bookingUuid;
        private UUID patientId;
        private String packageName;
        private Integer price;
        private String collectionDate;
        private String collectionSlot;
        private String phlebotomistName;
        private String phlebotomistPhone;
        private LabCollectionStatus status;
        private String reportUrl;
        private LocalDateTime bookedAt;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class MedicineOrderItemDto {
        private String medicineId;
        private String medicineName;
        private int quantity;
        private BigDecimal unitPrice;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class MedicineOrderDto {
        private Long id;
        private UUID orderUuid;
        private UUID patientId;
        private List<MedicineOrderItemDto> items;
        private BigDecimal total;
        private String deliverySlot;
        private MedicineOrderStatus status;
        private LocalDateTime placedAt;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class PlaceMedicineOrderRequest {
        private UUID patientId;
        private List<MedicineOrderItemDto> items;
        private String deliverySlot;
        private String deliveryAddress;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class AmbulanceBookingRequest {
        private UUID patientId;
        private String patientName;
        private AmbulanceVehicleType vehicleType;
        private String pickupAddress;
        private String destinationAddress;
        private String emergencyNote;
        private String contactPhone;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class AmbulanceBookingDto {
        private Long id;
        private UUID bookingUuid;
        private UUID patientId;
        private AmbulanceVehicleType vehicleType;
        private AmbulanceStatus status;
        private String pickupAddress;
        private String destinationAddress;
        private String driverName;
        private String driverPhone;
        private String vehicleNumber;
        private Integer estimatedMinutes;
        private LocalDateTime requestedAt;
        private LocalDateTime dispatchedAt;
        private LocalDateTime arrivedAt;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class EmergencyCallbackRequest {
        private String callerName;
        private String callerPhone;
        private String emergencyDescription;
        private String address;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class EmergencyCallbackDto {
        private Long id;
        private UUID callbackUuid;
        private String callerName;
        private String callerPhone;
        private String emergencyDescription;
        private EmergencyCallbackStatus status;
        private String assignedAgentName;
        private LocalDateTime requestedAt;
        private LocalDateTime resolvedAt;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class IpdAdmissionRequest {
        private UUID patientId;
        private String patientName;
        private String hospitalName;
        private String department;
        private String admissionReason;
        private WardType wardPreference;
        private LocalDate expectedAdmissionDate;
        private String attendingDoctorName;
        private String contactPhone;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class IpdAdmissionDto {
        private Long id;
        private UUID admissionUuid;
        private UUID patientId;
        private String patientName;
        private String hospitalName;
        private String department;
        private String admissionReason;
        private WardType wardType;
        private IpdAdmissionStatus status;
        private LocalDate expectedAdmissionDate;
        private LocalDate actualAdmissionDate;
        private LocalDate dischargeDate;
        private String bedNumber;
        private String attendingDoctorName;
        private LocalDateTime requestedAt;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class PharmacyRefillSubscriptionDto {
        private Long id;
        private UUID subscriptionUuid;
        private String medicineName;
        private String strip;
        private Integer pricePerDispatch;
        private RefillFrequency frequency;
        private LocalDate nextDispatchDate;
        private boolean active;
        private LocalDateTime createdAt;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class CreateRefillSubscriptionRequest {
        private String medicineName;
        private String strip;
        private Integer pricePerDispatch;
        private RefillFrequency frequency;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class AppointmentReminderDto {
        private Long id;
        private UUID appointmentUuid;
        private AppointmentReminderOffset offset;
        private LocalDateTime scheduledAt;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class SetAppointmentReminderRequest {
        private AppointmentReminderOffset offset;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class BedAvailabilityDto {
        private String hospitalName;
        private Map<WardType, Integer> wardAvailability;
        private LocalDateTime lastUpdated;
    }

    // ── Surgery Care ──────────────────────────────────────────────────────────

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class SurgeryRequestDto {
        private Long id;
        private UUID requestUuid;
        private UUID patientId;
        private String procedureName;
        private String category;
        private String preferredHospital;
        private SurgeryStatus status;
        private String careBuddyName;
        private String careBuddyPhone;
        private Integer estimatedCost;
        private String emiTenure;
        private LocalDate requestedDate;
        private LocalDateTime updatedAt;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class CreateSurgeryRequestRequest {
        private UUID patientId;
        private String procedureName;
        private String category;
        private String preferredHospital;
        private Integer estimatedCost;
        private String emiTenure;
    }

    // ── Dental ────────────────────────────────────────────────────────────────

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class DentalFindingDto {
        private Long id;
        private UUID patientId;
        private String dentistName;
        private LocalDate visitDate;
        private String finding;
        private String treatment;
        private String nextVisitIn;
        private String documentUrl;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class DentalPackageBookingDto {
        private Long id;
        private UUID bookingUuid;
        private UUID patientId;
        private DentalPackageType packageType;
        private String dentistName;
        private LocalDate scheduledDate;
        private Integer price;
        private String status;
    }

    // ── ABHA Health ID ────────────────────────────────────────────────────────

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class AbhaProfileDto {
        private String abhaNumber;
        private String name;
        private LocalDate dateOfBirth;
        private String gender;
        private Integer linkedHospitals;
        private Integer linkedRecords;
        private boolean verified;
        private LocalDateTime createdAt;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class AbhaConsentRequestDto {
        private Long id;
        private UUID consentUuid;
        private String requesterName;
        private String purpose;
        private AbhaConsentStatus status;
        private LocalDate requestedDate;
        private LocalDate expiryDate;
    }

    // ── Second Opinion ────────────────────────────────────────────────────────

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class SecondOpinionRequestDto {
        private Long id;
        private UUID requestUuid;
        private UUID patientId;
        private Long specialistDoctorId;
        private String specialistName;
        private String cancerType;
        private String originalDiagnosis;
        private SecondOpinionStatus status;
        private String opinionSummary;
        private LocalDateTime requestedAt;
        private LocalDateTime completedAt;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class CreateSecondOpinionRequest {
        private UUID patientId;
        private Long specialistDoctorId;
        private String cancerType;
        private String originalDiagnosis;
        private List<UUID> attachedRecordIds;
    }

    // ── Digital Prescription ──────────────────────────────────────────────────

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class DigitalPrescriptionDto {
        private Long id;
        private UUID prescriptionUuid;
        private String rxId;
        private UUID appointmentUuid;
        private Long doctorId;
        private String doctorName;
        private String doctorSpecialty;
        private UUID patientId;
        private String patientName;
        private String clinicalNotes;
        private List<String> medications;
        private LocalDate issuedDate;
        private DigitalPrescriptionStatus status;
        private String pdfUrl;
        private LocalDateTime generatedAt;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class GeneratePrescriptionRequest {
        private UUID appointmentUuid;
        private String clinicalNotes;
        private List<String> medications;
    }

    // ── Cancer / Oncology Care Journey ────────────────────────────────────────

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class OncologyJourneyDto {
        private Long id;
        private UUID journeyUuid;
        private UUID patientId;
        private String cancerType;
        private String currentStage;
        private List<OncologyJourneyStepDto> steps;
        private List<ChemoSessionDto> chemoSchedule;
        private LocalDateTime startedAt;
        private LocalDateTime updatedAt;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class OncologyJourneyStepDto {
        private OncologyStage stage;
        private String label;
        private boolean completed;
        private String detail;
        private LocalDateTime completedAt;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class ChemoSessionDto {
        private Integer cycleNumber;
        private LocalDate scheduledDate;
        private String drug;
        private String status;
    }

    // ── Mental Health ─────────────────────────────────────────────────────────

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class MentalHealthSessionDto {
        private Long id;
        private UUID sessionUuid;
        private UUID patientId;
        private Long therapistId;
        private String therapistName;
        private String therapistSpecialty;
        private MentalHealthSessionType sessionType;
        private LocalDate sessionDate;
        private LocalTime sessionTime;
        private Integer durationMinutes;
        private BigDecimal fee;
        private String status;
        private LocalDateTime bookedAt;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class BookMentalHealthSessionRequest {
        private UUID patientId;
        private Long therapistId;
        private MentalHealthSessionType sessionType;
        private LocalDate sessionDate;
        private LocalTime sessionTime;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class MoodCheckInDto {
        private Long id;
        private UUID patientId;
        private Integer moodScore;
        private String note;
        private LocalDate checkInDate;
        private LocalDateTime loggedAt;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class LogMoodRequest {
        private UUID patientId;
        private Integer moodScore;
        private String note;
    }

    // ── Insurance Claims ──────────────────────────────────────────────────────

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class InsuranceClaimDto {
        private Long id;
        private UUID claimUuid;
        private String claimNumber;
        private UUID patientId;
        private String hospitalName;
        private String diagnosis;
        private LocalDate admissionDate;
        private BigDecimal claimedAmount;
        private BigDecimal approvedAmount;
        private InsuranceClaimStatus status;
        private String tpaName;
        private String policyNumber;
        private LocalDateTime submittedAt;
        private LocalDateTime updatedAt;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class IntimateInsuranceClaimRequest {
        private UUID patientId;
        private String hospitalName;
        private String diagnosis;
        private LocalDate admissionDate;
        private BigDecimal estimatedAmount;
        private String tpaName;
        private String policyNumber;
    }

    // ── OPD Queue ─────────────────────────────────────────────────────────────

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class OpdQueueEntryDto {
        private Long id;
        private UUID queueUuid;
        private UUID patientId;
        private Long doctorId;
        private String doctorName;
        private Integer queuePosition;
        private Integer estimatedWaitMinutes;
        private OpdQueueStatus status;
        private LocalDateTime joinedAt;
        private LocalDateTime calledAt;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class JoinOpdQueueRequest {
        private UUID patientId;
        private Long doctorId;
        private ConsultationMode mode;
    }

    // ── Hospital Network ──────────────────────────────────────────────────────

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class NetworkHospitalDto {
        private Long id;
        private UUID hospitalUuid;
        private String name;
        private String address;
        private String city;
        private Double distanceKm;
        private Double rating;
        private Integer totalBeds;
        private boolean cashless;
        private boolean nablAccredited;
        private boolean nabhAccredited;
        private boolean emergencyAvailable;
        private List<String> specialties;
        private String networkName;
        private HospitalNetworkType networkType;
        private String contactPhone;
        private String mapsUrl;
    }

    // ── Mana Gold ─────────────────────────────────────────────────────────────

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class GoldMembershipDto {
        private Long id;
        private UUID membershipUuid;
        private UUID patientId;
        private GoldPlanTier planTier;
        private GoldMembershipStatus status;
        private BigDecimal monthlyPrice;
        private LocalDate startDate;
        private LocalDate renewalDate;
        private Integer freeConsultsUsed;
        private Integer freeConsultsTotal;
        private LocalDateTime createdAt;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class SubscribeGoldRequest {
        private UUID patientId;
        private GoldPlanTier planTier;
    }

    // ── Round 6: Condition Groups, Language, Insurance Coverage ───────────────

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class ConditionGroupDto {
        private String id;
        private ConditionGroup group;
        private String label;
        private String mappedSpecialty;
        private Integer availableDoctors;
        private String avgWaitMin;
        private String startingPrice;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class LanguagePreferenceRequest {
        private UUID patientId;
        private ConsultLanguage preferredLanguage;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class InsuranceCoverageDto {
        private String procedureId;
        private String procedureName;
        private InsuranceCoverageStatus status;
        private String policyNumber;
        private String insurer;
        private Long sumInsured;
        private Long amountUsed;
        private Long amountAvailable;
        private Boolean cashlessEligible;
        private String notes;
    }

    // ── Round 7 DTOs ──────────────────────────────────────────────────────────

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class LabCategoryDto {
        private String id;
        private LabCategory category;
        private String label;
        private String icon;
        private Integer packageCount;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class IndividualLabTestDto {
        private String id;
        private String name;
        private Long price;
        private Long originalPrice;
        private String reportTurnaround;
        private List<String> availability;
        private Boolean fastingRequired;
        private Integer fastingHours;
        private String sampleType;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class SurgeryConditionShortcutDto {
        private String id;
        private SurgeryCondition condition;
        private String label;
        private String mappedCategory;
        private String icon;
        private String color;
        private Integer availableSurgeons;
        private String startingCost;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class ExpertOpinionRequestDto {
        private UUID patientId;
        private String cancerType;
        private String reportNotes;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class ExpertOpinionStatusDto {
        private String requestId;
        private ExpertOpinionStatus status;
        private String assignedExperts;
        private String expectedCompletionDate;
        private String partnerInstitution;
        private String notes;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class DoctorAvailabilityFilterDto {
        private Boolean walkInOnly;
        private Boolean instantConfirmationOnly;
        private SortOption sortBy;
        private String specialty;
        private String department;
    }

    // ── Round 8 DTOs ──────────────────────────────────────────────────────────

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class DoctorDto {
        private Long id;
        private String name;
        private String specialty;
        private List<String> qualifications;
        private Integer experienceYears;
        private BigDecimal consultationFee;
        private Boolean verifiedBadge;
        private String registrationNumber;
        private String medicalCouncil;
        private String phone;
        private String clinicName;
        private String clinicAddress;
        private Integer verifiedCommunityConsultations;
        private List<ConsultationMode> consultationModes;
        private List<SlotDto> slots;
    }

    public record SlotDto(LocalDate date, LocalTime startTime, LocalTime endTime) {}

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class RadiologyCenterDto {
        private String id;
        private String name;
        private String address;
        private Double distanceKm;
        private List<String> accreditation;
        private List<String> availableModalities;
        private String reportTurnaround;
        private Double rating;
        private Boolean homeService;
        private Boolean openNow;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class BloodBankAvailabilityDto {
        private String bloodType;
        private Integer units;
        private String status;
        private String centerName;
    }
}
