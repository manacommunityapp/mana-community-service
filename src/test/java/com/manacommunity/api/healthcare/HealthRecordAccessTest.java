package com.manacommunity.api.healthcare;

import com.manacommunity.api.healthcare.controller.*;
import com.manacommunity.api.healthcare.entity.*;
import com.manacommunity.api.healthcare.repository.*;
import com.manacommunity.api.healthcare.service.*;
import com.manacommunity.api.support.BaseWebMvcTest;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import com.manacommunity.platform.privacy.HealthDataAccessAspect;
import com.manacommunity.platform.privacy.HealthDataAccessLogRepository;
import com.manacommunity.platform.privacy.HealthDataAccessLogger;
import com.manacommunity.platform.privacy.HealthDataAccessLogger.HealthDataAccessLog;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.security.CommunityMembershipService;
import com.manacommunity.api.healthcare.security.CaregiverAccess;
import com.manacommunity.api.privacy.ConsentRecordRepository;
import com.manacommunity.api.privacy.PrivacyNoticeMetadata;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.EnableAspectJAutoProxy;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.ResultActions;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Who may see and change health records, through the real controllers, services and access log. */
@WebMvcTest({ReferralController.class, PrescriptionFollowupController.class, NoShowController.class,
        ProviderCredentialController.class, DiagnosticsSlaController.class, DoctorUtilizationController.class,
        CaregiverConsentController.class})
@Import({HealthRecordAccessTest.Config.class, ReferralService.class, PrescriptionFollowupService.class,
        NoShowService.class, ProviderCredentialService.class, DiagnosticsSlaService.class,
        DoctorUtilizationService.class, CaregiverConsentService.class,
        CaregiverAccess.class, LoggedInUserService.class, HealthDataAccessAspect.class, HealthDataAccessLogger.class})
@AutoConfigureMockMvc(addFilters = false)
class HealthRecordAccessTest extends BaseWebMvcTest {

    @TestConfiguration
    @EnableMethodSecurity
    @EnableAspectJAutoProxy(proxyTargetClass = true)
    static class Config {
    }

    private static final long HERE = 10L;
    private static final long ELSEWHERE = 20L;
    private static final long PATIENT = 42L;
    private static final long CAREGIVER = 43L;

    @MockitoBean private ReferralRepository referrals;
    @MockitoBean private PrescriptionFollowupRepository followups;
    @MockitoBean private AppointmentNoShowRepository noShows;
    @MockitoBean private ProviderCredentialRepository credentials;
    @MockitoBean private DiagnosticsSlaRepository diagnostics;
    @MockitoBean private DoctorSlotUtilizationRepository utilization;
    @MockitoBean private CaregiverConsentRepository consents;
    @MockitoBean private HealthDataAccessLogRepository accessLog;
    @MockitoBean private ConsentRecordRepository consentRecords;
    @MockitoBean private PrivacyNoticeMetadata notice;

    private final AppointmentNoShow noShow = new AppointmentNoShow();
    private final ProviderCredential credential = new ProviderCredential();
    private final PrescriptionFollowup followup = new PrescriptionFollowup();
    private final CaregiverConsent consent = new CaregiverConsent();

    @BeforeEach
    void records() {
        noShow.setCommunityId(HERE);
        credential.setCommunityId(HERE);
        followup.setCommunityId(HERE);
        followup.setPatientUserId(PATIENT);
        consent.setCommunityId(HERE);
        consent.setPatientUserId(PATIENT);
        consent.setCaregiverUserId(CAREGIVER);
        when(noShows.findById(1L)).thenReturn(Optional.of(noShow));
        when(credentials.findById(1L)).thenReturn(Optional.of(credential));
        when(followups.findById(1L)).thenReturn(Optional.of(followup));
        when(consents.findById(1L)).thenReturn(Optional.of(consent));
        AppUser caregiver = new AppUser();
        caregiver.setId(CAREGIVER);
        caregiver.setFullName("Asha Rao");
        when(userRepository.findById(CAREGIVER)).thenReturn(Optional.of(caregiver));
        when(communityMembershipService.getAuthorizedCommunityIds(caregiver)).thenReturn(Set.of(HERE));
        when(noShows.save(any())).thenAnswer(i -> i.getArgument(0));
        when(credentials.save(any())).thenAnswer(i -> i.getArgument(0));
        when(followups.save(any())).thenAnswer(i -> i.getArgument(0));
        when(consents.save(any())).thenAnswer(i -> i.getArgument(0));
    }

    @AfterEach
    void signOut() {
        SecurityContextHolder.clearContext();
    }

    private static Authentication as(long id, String role, long community) {
        var authorities = List.of(new SimpleGrantedAuthority("ROLE_" + role));
        return new UsernamePasswordAuthenticationToken(
                new UserPrincipal(id, "u@test", "x", authorities, new AppUser(), community), null, authorities);
    }

    /** Somebody in an ordinary staff role that an administrator gave one healthcare permission. */
    private static Authentication holding(String permission, long community) {
        var authorities = List.of(new SimpleGrantedAuthority("ROLE_CLINIC_DESK"), new SimpleGrantedAuthority(permission));
        return new UsernamePasswordAuthenticationToken(
                new UserPrincipal(7L, "desk@test", "x", authorities, new AppUser(), community), null, authorities);
    }

    private ResultActions call(String method, String path, String body, Authentication who) throws Exception {
        // This test runs without the security filters, so nothing else would put the caller in place.
        SecurityContextHolder.getContext().setAuthentication(who);
        return mockMvc.perform(request(HttpMethod.valueOf(method), path)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @ParameterizedTest
    @CsvSource({
            "GET,/api/healthcare/referrals", "GET,/api/healthcare/referrals/pending",
            "GET,/api/healthcare/referrals/patient/99", "POST,/api/healthcare/referrals",
            "PUT,/api/healthcare/referrals/1/accept", "PUT,/api/healthcare/referrals/1/outcome",
            "GET,/api/healthcare/followups", "GET,/api/healthcare/followups/pending",
            "GET,/api/healthcare/followups/patient/99", "POST,/api/healthcare/followups",
            "GET,/api/healthcare/no-shows", "GET,/api/healthcare/no-shows/patient/99/count",
            "POST,/api/healthcare/no-shows", "PUT,/api/healthcare/no-shows/1/waive",
            "PUT,/api/healthcare/no-shows/1/confirm",
            "GET,/api/healthcare/credentials", "GET,/api/healthcare/credentials/provider/5",
            "GET,/api/healthcare/credentials/expiring", "POST,/api/healthcare/credentials",
            "PUT,/api/healthcare/credentials/1", "PUT,/api/healthcare/credentials/1/verify",
            "GET,/api/healthcare/diagnostics", "GET,/api/healthcare/diagnostics/breaches",
            "GET,/api/healthcare/diagnostics/patient/99", "POST,/api/healthcare/diagnostics",
            "PUT,/api/healthcare/diagnostics/1/delivered", "PUT,/api/healthcare/diagnostics/1/escalate",
            "PUT,/api/healthcare/diagnostics/1/status",
            "GET,/api/healthcare/utilization", "GET,/api/healthcare/utilization/summary",
            "GET,/api/healthcare/caregiver-consents?patientId=99", "GET,/api/healthcare/caregiver-consents/patient/99"})
    void neighboursAndFacilityStaffAreRefused(String method, String path) throws Exception {
        String body = "{\"reason\":\"x\",\"appointmentId\":1,\"doctorId\":1,\"patientUserId\":99}";
        call(method, path, body, as(PATIENT, "RESIDENT", HERE)).andExpect(status().isForbidden());
        call(method, path, body, as(7L, "FACILITY_MANAGER", HERE)).andExpect(status().isForbidden());
    }

    @ParameterizedTest
    @CsvSource({"referrals", "referrals/pending", "referrals/patient/99", "followups", "followups/pending",
            "followups/patient/99", "no-shows", "no-shows/patient/99/count", "credentials", "credentials/provider/5",
            "credentials/expiring", "diagnostics", "diagnostics/breaches", "diagnostics/patient/99", "utilization",
            "utilization/summary", "caregiver-consents?patientId=99", "caregiver-consents/patient/99"})
    void aRoleGivenAHealthcarePermissionSeesTheRecords(String path) throws Exception {
        call("GET", "/api/healthcare/" + path, "", holding("View Healthcare Admin", HERE)).andExpect(status().isOk());
        call("GET", "/api/healthcare/" + path, "", holding("Manage Healthcare", HERE)).andExpect(status().isOk());
        call("GET", "/api/healthcare/" + path, "", holding("View Visitors", HERE)).andExpect(status().isForbidden());
    }

    @ParameterizedTest
    @CsvSource({"PUT,no-shows/1/waive,403", "PUT,no-shows/1/confirm,403", "PUT,credentials/1/verify,403",
            "PUT,followups/1/complete,404", "PUT,caregiver-consents/1/revoke,404"})
    void onlyTheManagePermissionChangesRecordsAndOnlyInItsOwnSociety(String method, String path, int refused) throws Exception {
        String address = "/api/healthcare/" + path;
        call(method, address, "{}", holding("View Healthcare Admin", HERE)).andExpect(status().is(refused));
        call(method, address, "{}", holding("Manage Healthcare", ELSEWHERE)).andExpect(status().isNotFound());
        verify(noShows, never()).save(any());
        verify(credentials, never()).save(any());
        verify(followups, never()).save(any());
        verify(consents, never()).save(any());

        call(method, address, "{}", holding("Manage Healthcare", HERE)).andExpect(status().isOk());
    }

    @ParameterizedTest
    @CsvSource({"referrals", "followups", "no-shows", "credentials", "diagnostics", "utilization"})
    void lookingIsNotEnoughToAddRecords(String path) throws Exception {
        String body = "{\"appointmentId\":1,\"doctorId\":1,\"patientUserId\":99}";
        call("POST", "/api/healthcare/" + path, body, holding("View Healthcare Admin", HERE)).andExpect(status().isForbidden());
    }

    @ParameterizedTest
    @CsvSource({"/api/healthcare/referrals/patient/42", "/api/healthcare/followups/patient/42",
            "/api/healthcare/diagnostics/patient/42", "/api/healthcare/no-shows/patient/42/count",
            "/api/healthcare/caregiver-consents/patient/42", "/api/healthcare/caregiver-consent?patientId=42",
            "/api/healthcare/caregiver-consents", "/api/healthcare/caregiver-consents/caregiver"})
    void patientSeesTheirOwn(String path) throws Exception {
        call("GET", path, "", as(PATIENT, "RESIDENT", HERE)).andExpect(status().isOk());
    }

    @ParameterizedTest
    @CsvSource({"no-shows/1/waive", "no-shows/1/confirm", "credentials/1/verify", "followups/1/complete",
            "caregiver-consents/1/revoke"})
    void adminActsOnlyInTheirOwnSociety(String path) throws Exception {
        call("PUT", "/api/healthcare/" + path, "{}", as(1L, "COMMUNITY_ADMIN", ELSEWHERE)).andExpect(status().isNotFound());
        verify(noShows, never()).save(any());
        verify(credentials, never()).save(any());
        verify(followups, never()).save(any());
        verify(consents, never()).save(any());

        call("PUT", "/api/healthcare/" + path, "{}", as(1L, "COMMUNITY_ADMIN", HERE)).andExpect(status().isOk());
        call("PUT", "/api/healthcare/" + path, "{}", as(1L, "SUPER_ADMIN", ELSEWHERE)).andExpect(status().isOk());
    }

    @Test
    void onlyThePatientOrTheOfficeCompletesAFollowUp() throws Exception {
        call("PUT", "/api/healthcare/followups/1/complete", "{}", as(99L, "RESIDENT", HERE)).andExpect(status().isNotFound());
        verify(followups, never()).save(any());
        call("PUT", "/api/healthcare/followups/1/complete", "{}", as(PATIENT, "RESIDENT", HERE)).andExpect(status().isOk());
    }

    @Test
    void consentIsGivenOnlyByThePatient() throws Exception {
        String forPatient = "{\"id\":1,\"patientUserId\":42,\"caregiverUserId\":99}";
        call("POST", "/api/healthcare/caregiver-consents", forPatient, as(99L, "RESIDENT", HERE)).andExpect(status().isForbidden());
        call("POST", "/api/healthcare/caregiver-consents", forPatient, as(1L, "ADMIN", HERE)).andExpect(status().isForbidden());
        verify(consents, never()).save(any());

        // The mobile app leaves the patient out; and an id must not overwrite somebody's consent.
        call("POST", "/api/healthcare/caregiver-consents", "{\"id\":1,\"caregiverUserId\":43,\"caregiverName\":\"asha rao \",\"relationship\":\"Sister\",\"consentScope\":\"VIEW_RECORDS\"}", as(PATIENT, "RESIDENT", HERE))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.patientUserId").value(42))
                .andExpect(jsonPath("$.id").isEmpty());
    }

    @Test
    void consentIsRevokedByThoseItConcerns() throws Exception {
        call("DELETE", "/api/healthcare/caregiver-consent/1", "", as(99L, "RESIDENT", HERE)).andExpect(status().isNotFound());
        verify(consents, never()).save(any());
        call("DELETE", "/api/healthcare/caregiver-consent/1", "", as(CAREGIVER, "RESIDENT", HERE)).andExpect(status().isOk());
        call("DELETE", "/api/healthcare/caregiver-consent/1", "", as(PATIENT, "RESIDENT", HERE)).andExpect(status().isOk());
    }

    @Test
    void aNewCredentialIsNeverAlreadyVerified() throws Exception {
        call("POST", "/api/healthcare/credentials", "{\"id\":1,\"providerId\":5,\"verified\":true,\"verifiedBy\":9}",
                as(1L, "ADMIN", HERE))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.verified").value(false))
                .andExpect(jsonPath("$.verifiedBy").isEmpty())
                .andExpect(jsonPath("$.id").isEmpty());
    }

    @Test
    @SuppressWarnings("unchecked")
    void accessLogNamesTheReaderAndEveryPatientSeen() throws Exception {
        when(referrals.findByCommunityIdOrderByCreatedAtDesc(HERE)).thenReturn(List.of(referral(7L, 42L), referral(8L, 99L)));

        call("GET", "/api/healthcare/referrals", "", as(1L, "ADMIN", HERE)).andExpect(status().isOk());

        ArgumentCaptor<Iterable<HealthDataAccessLog>> saved = ArgumentCaptor.forClass(Iterable.class);
        verify(accessLog).saveAll(saved.capture());
        assertThat(saved.getValue()).extracting(HealthDataAccessLog::getAccessorId, HealthDataAccessLog::getSubjectUserId,
                        HealthDataAccessLog::getRecordId, HealthDataAccessLog::getCommunityId)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(1L, 42L, "7", HERE),
                        org.assertj.core.groups.Tuple.tuple(1L, 99L, "8", HERE));
    }

    @Test
    void aFailingAccessLogDoesNotBlockTheRead() throws Exception {
        when(referrals.findByCommunityIdAndPatientUserId(anyLong(), anyLong())).thenReturn(List.of(referral(7L, 42L)));
        when(accessLog.saveAll(any())).thenThrow(new IllegalStateException("down"));
        call("GET", "/api/healthcare/referrals/patient/42", "", as(PATIENT, "RESIDENT", HERE)).andExpect(status().isOk());
    }

    private void caregiverHolds(String scope, LocalDate from, LocalDate until) {
        consent.setConsentScope(scope);
        consent.setValidFrom(from);
        consent.setValidUntil(until);
        when(consents.findByCommunityIdAndPatientUserIdAndCaregiverUserIdAndRevokedFalse(HERE, PATIENT, CAREGIVER))
                .thenReturn(List.of(consent));
    }

    private int caregiverReads(String records) throws Exception {
        return call("GET", "/api/healthcare/" + records + "/patient/42", "", as(CAREGIVER, "RESIDENT", HERE))
                .andReturn().getResponse().getStatus();
    }

    @Test
    void aCaregiverSeesWhatTheConsentCovers() throws Exception {
        assertThat(caregiverReads("referrals")).isEqualTo(403);

        caregiverHolds("BOOK_APPOINTMENTS, VIEW_RECORDS", LocalDate.now(), LocalDate.now());
        assertThat(List.of(caregiverReads("referrals"), caregiverReads("followups"), caregiverReads("diagnostics")))
                .containsOnly(200);
        // Nothing else: not another patient, not the community's list, and no changes.
        call("GET", "/api/healthcare/referrals/patient/99", "", as(CAREGIVER, "RESIDENT", HERE)).andExpect(status().isForbidden());
        call("GET", "/api/healthcare/referrals", "", as(CAREGIVER, "RESIDENT", HERE)).andExpect(status().isForbidden());
        call("PUT", "/api/healthcare/followups/1/complete", "{}", as(CAREGIVER, "RESIDENT", HERE)).andExpect(status().isNotFound());

        caregiverHolds("RECEIVE_REPORTS", LocalDate.now(), null);
        assertThat(caregiverReads("diagnostics")).isEqualTo(200);
        assertThat(caregiverReads("referrals")).isEqualTo(403);

        caregiverHolds("BOOK_APPOINTMENTS", LocalDate.now(), null);
        assertThat(caregiverReads("diagnostics")).isEqualTo(403);
    }

    @Test
    void aConsentCountsOnlyBetweenItsDates() throws Exception {
        caregiverHolds("VIEW_RECORDS", LocalDate.now().plusDays(1), null);
        assertThat(caregiverReads("referrals")).isEqualTo(403);
        caregiverHolds("VIEW_RECORDS", LocalDate.now().minusDays(9), LocalDate.now().minusDays(1));
        assertThat(caregiverReads("referrals")).isEqualTo(403);
    }

    @ParameterizedTest
    @CsvSource({"43,Asha Roa", "99,Asha Rao", "42,Asha Rao", "43,"})
    void aMistypedCaregiverIsRefused(long caregiverId, String name) throws Exception {
        String body = "{\"caregiverUserId\":" + caregiverId + ",\"caregiverName\":" + (name == null ? "null" : "\"" + name + "\"")
                + ",\"relationship\":\"Sister\",\"consentScope\":\"VIEW_RECORDS\"}";
        call("POST", "/api/healthcare/caregiver-consents", body, as(PATIENT, "RESIDENT", HERE)).andExpect(status().isBadRequest());
        verify(consents, never()).save(any());
    }

    @Test
    void aNewConsentReplacesTheOldOne() throws Exception {
        caregiverHolds("VIEW_RECORDS", LocalDate.now(), null);
        call("POST", "/api/healthcare/caregiver-consents",
                "{\"caregiverUserId\":43,\"caregiverName\":\"Asha Rao\",\"relationship\":\"Sister\",\"consentScope\":\"RECEIVE_REPORTS\"}",
                as(PATIENT, "RESIDENT", HERE)).andExpect(status().isCreated());
        assertThat(consent.getRevoked()).isTrue();
    }

    private static Referral referral(long id, long patient) {
        Referral r = new Referral();
        r.setId(id);
        r.setCommunityId(HERE);
        r.setPatientUserId(patient);
        return r;
    }
}
