package com.manacommunity.api.health;

import com.manacommunity.api.emergency.service.MedicalRequestAlert;
import com.manacommunity.api.health.controller.HealthDirectoryApiController;
import com.manacommunity.api.health.dto.HealthDtos.*;
import com.manacommunity.api.health.repository.*;
import com.manacommunity.api.health.service.HealthDomainService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Health features with nothing behind them say so, and real ones never fill gaps with made-up values. */
@ExtendWith(MockitoExtension.class)
class HealthNoInventedDataTest {

    private static final String ID = "3f0c1c52-5d0e-4a53-9f0a-0d6b3f1f7a11";

    @Mock private HealthProviderRepository providerRepository;
    @Mock private HealthDoctorRepository doctorRepository;
    @Mock private HealthSpecialtyRepository specialtyRepository;
    @Mock private HealthClinicRepository clinicRepository;
    @Mock private HealthQualificationRepository qualificationRepository;
    @Mock private HealthRegistrationRepository registrationRepository;
    @Mock private HealthAppointmentRepository appointmentRepository;
    @Mock private HealthPatientRepository patientRepository;
    @Mock private HealthPatientConsentRepository consentRepository;
    @Mock private HealthMedicalRecordRepository medicalRecordRepository;
    @Mock private HealthCampRepository campRepository;
    @Mock private HealthCampRegistrationRepository campRegistrationRepository;
    @Mock private HealthBenefitUsageRepository benefitUsageRepository;
    @Mock private HealthCareJourneyRepository careJourneyRepository;
    @Mock private HealthLabHomeCollectionRepository labHomeCollectionRepository;
    @Mock private HealthMedicineOrderRepository medicineOrderRepository;
    @Mock private HealthAmbulanceBookingRepository ambulanceBookingRepository;
    @Mock private HealthEmergencyCallbackRepository emergencyCallbackRepository;
    @Mock private HealthIpdAdmissionRepository ipdAdmissionRepository;
    @Mock private MedicalRequestAlert staffAlert;
    @InjectMocks private HealthDomainService service;

    @ParameterizedTest
    @CsvSource({
            "GET,/pharmacy/subscriptions/my", "POST,/pharmacy/subscriptions", "PATCH,/pharmacy/subscriptions/1/toggle",
            "POST,/appointments/" + ID + "/reminder", "DELETE,/appointments/" + ID + "/reminder",
            "POST,/appointments/language-preference", "GET,/ipd/bed-availability?hospital=AIIMS",
            "POST,/surgery/request", "GET,/surgery/my", "GET,/surgery/insurance-coverage/knee",
            "GET,/dental/findings/" + ID, "POST,/dental/packages/book",
            "GET,/abha/profile", "POST,/abha/link", "GET,/abha/consent-requests",
            "PATCH,/abha/consent-requests/" + ID + "/approve", "PATCH,/abha/consent-requests/" + ID + "/revoke",
            "POST,/second-opinion/request", "GET,/second-opinion/my", "POST,/cancer/expert-opinion",
            "POST,/prescriptions/generate", "GET,/prescriptions/my", "GET,/oncology/journey/my",
            "POST,/mental-health/sessions/book", "GET,/mental-health/sessions/my",
            "POST,/mental-health/mood", "GET,/mental-health/mood/history",
            "POST,/insurance/claims/intimate", "GET,/insurance/claims/my", "GET,/insurance/claims/" + ID,
            "POST,/queue/join", "GET,/queue/my", "DELETE,/queue/leave", "GET,/hospitals/network",
            "POST,/gold/subscribe", "GET,/gold/my", "DELETE,/gold/cancel",
            "GET,/labs/individual-tests", "GET,/radiology/centers", "GET,/blood-bank/availability"
    })
    void aFeatureThatIsNotBuiltSaysSo(String method, String path) throws Exception {
        HealthDomainService unused = mock(HealthDomainService.class);
        MockMvcBuilders.standaloneSetup(new HealthDirectoryApiController(unused)).build()
                .perform(request(HttpMethod.valueOf(method), "/api/health" + path))
                .andExpect(status().isNotImplemented())
                .andExpect(status().reason(startsWith("Not available yet: ")));
        verifyNoInteractions(unused);
    }

    @Test
    void aResidentWithNoBenefitRecordHasNoAllowance() {
        when(benefitUsageRepository.findByTenantIdAndResidentUserId(1L, 7L)).thenReturn(Optional.empty());

        BenefitsSummaryDto summary = service.getBenefitsSummary(1L, 7L);

        assertThat(summary.getCommunityAllowance()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(summary.getRemainingAllowance()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(summary.getCashlessActive()).isFalse();
    }

    @Test
    void aNewAmbulanceRequestNamesNoDriverVehicleOrArrivalTime() {
        when(ambulanceBookingRepository.save(any())).thenAnswer(i -> i.getArgument(0));

        AmbulanceBookingDto booking = service.bookAmbulance(1L, 7L, new AmbulanceBookingRequest());

        assertThat(booking.getDriverName()).isNull();
        assertThat(booking.getDriverPhone()).isNull();
        assertThat(booking.getVehicleNumber()).isNull();
        assertThat(booking.getEstimatedMinutes()).isNull();
    }

    @Test
    void aNewEmergencyCallbackIsNotShownAsAssigned() {
        when(emergencyCallbackRepository.save(any())).thenAnswer(i -> i.getArgument(0));

        assertThat(service.requestEmergencyCallback(1L, 7L, new EmergencyCallbackRequest()).getAssignedAgentName()).isNull();
    }

    @Test
    void referenceListsCarryNoInventedCountsWaitsOrPrices() {
        assertThat(service.getConditionGroups(1L)).isNotEmpty().allSatisfy(g -> {
            assertThat(g.getAvailableDoctors()).isNull();
            assertThat(g.getAvgWaitMin()).isNull();
            assertThat(g.getStartingPrice()).isNull();
        });
        assertThat(service.getLabCategories(1L, 7L)).isNotEmpty().allSatisfy(c -> assertThat(c.getPackageCount()).isNull());
        assertThat(service.getSurgeryConditionShortcuts(1L, 7L)).isNotEmpty().allSatisfy(s -> {
            assertThat(s.getAvailableSurgeons()).isNull();
            assertThat(s.getStartingCost()).isNull();
        });
    }
}
