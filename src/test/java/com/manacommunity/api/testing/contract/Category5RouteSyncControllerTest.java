package com.manacommunity.api.testing.contract;

import com.manacommunity.api.common.IdempotencyService;
import com.manacommunity.api.finance.controller.RechargeController;
import com.manacommunity.api.finance.controller.RechargeController.MobileOperatorDto;
import com.manacommunity.api.finance.service.RechargeService;
import com.manacommunity.api.healthcare.controller.CaregiverConsentController;
import com.manacommunity.api.healthcare.controller.NoShowController;
import com.manacommunity.api.healthcare.controller.ReferralController;
import com.manacommunity.api.healthcare.entity.AppointmentNoShow;
import com.manacommunity.api.healthcare.entity.CaregiverConsent;
import com.manacommunity.api.healthcare.entity.Referral;
import com.manacommunity.api.healthcare.service.CaregiverConsentService;
import com.manacommunity.api.healthcare.service.NoShowService;
import com.manacommunity.api.healthcare.service.ReferralService;
import com.manacommunity.api.hrm.service.HrEmployeeService;
import com.manacommunity.api.iot.metering.MeteringEnums.MeterType;
import com.manacommunity.api.iot.metering.SmartMeterController;
import com.manacommunity.api.iot.metering.SmartMeterService;
import com.manacommunity.api.iot.metering.dto.MeteringDtos.UtilityConsumptionSummaryDto;
import com.manacommunity.api.mw.controller.MwWorkforcePoolController;
import com.manacommunity.api.mw.entity.MwEngagementContract;
import com.manacommunity.api.mw.service.MwWorkforcePoolService;
import com.manacommunity.api.platform.tenant.TenantRateLimitService;
import com.manacommunity.api.support.BaseWebMvcTest;
import com.manacommunity.api.trip.controller.TripController;
import com.manacommunity.api.trip.entity.TripBooking;
import com.manacommunity.api.trip.service.TripService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest({
        TripController.class,
        SmartMeterController.class,
        MwWorkforcePoolController.class,
        RechargeController.class,
        CaregiverConsentController.class,
        ReferralController.class,
        NoShowController.class
})
class Category5RouteSyncControllerTest extends BaseWebMvcTest {

    @MockitoBean private TripService tripService;
    @MockitoBean private SmartMeterService smartMeterService;
    @MockitoBean private MwWorkforcePoolService poolService;
    @MockitoBean private LoggedInUserService loggedInUserService;
    @MockitoBean private HrEmployeeService employeeService;
    @MockitoBean private IdempotencyService idempotencyService;
    @MockitoBean private RechargeService rechargeService;
    @MockitoBean private CaregiverConsentService consentService;
    @MockitoBean private ReferralService referralService;
    @MockitoBean private NoShowService noShowService;

    private Authentication auth(long userId, long communityId, String role) {
        var authorities = List.of(new SimpleGrantedAuthority("ROLE_" + role));
        UserPrincipal principal = new UserPrincipal(
                userId, "user" + userId + "@mana.test", "secret", authorities, null, communityId);
        return new UsernamePasswordAuthenticationToken(principal, null, authorities);
    }

    @Test
    void alignedRoutesRespondOnFrontendExpectedPathsAndMethods() throws Exception {
        when(tenantRateLimitService.checkTenant(any()))
                .thenReturn(new TenantRateLimitService.TenantRateLimitResult(true, 600, 599, 9_999_999_999L));
        Authentication adminAuth = auth(1L, 10L, "ADMIN");

        TripBooking booking = new TripBooking();
        booking.setId("BKG-1");
        when(tripService.bookTrip(eq("T-1"), eq(1L), any())).thenReturn(booking);
        when(tripService.checkInPassenger("BKG-1")).thenReturn(booking);

        mockMvc.perform(post("/api/trips/T-1/join").with(authentication(adminAuth)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"participants\":1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("BKG-1"));

        mockMvc.perform(post("/api/trips/T-1/checkin/scan").with(authentication(adminAuth)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bookingId\":\"BKG-1\",\"scannedBy\":\"1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("BKG-1"));

        when(smartMeterService.getConsumptionSummary(eq(10L), eq(LocalDate.of(2026, 12, 1)), eq(LocalDate.of(2026, 12, 8))))
                .thenReturn(List.of(UtilityConsumptionSummaryDto.builder()
                        .meterType(MeterType.WATER_METER)
                        .totalUnits(new BigDecimal("142.50"))
                        .readingCount(12)
                        .meterCount(3)
                        .build()));

        mockMvc.perform(get("/api/v1/iot/metering/community/10/consumption")
                        .param("from", "2026-12-01")
                        .param("to", "2026-12-08")
                        .with(authentication(adminAuth)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].meterType").value("WATER_METER"))
                .andExpect(jsonPath("$[0].totalUnits").value(142.5));

        AppUser user = new AppUser();
        user.setId(1L);
        when(loggedInUserService.resolve(any(UserPrincipal.class))).thenReturn(user);
        MwEngagementContract contract = new MwEngagementContract();
        contract.setId(77L);
        contract.setWorkerConsented(true);
        when(poolService.consentToContractByApplication(1L, 55L)).thenReturn(contract);

        mockMvc.perform(put("/api/v1/mw/pool/my-applications/55/consent")
                        .with(authentication(adminAuth)).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.workerConsented").value(true));

        when(rechargeService.getOperators()).thenReturn(List.of(
                MobileOperatorDto.builder().id("JIO").name("Reliance Jio").shortName("Jio").circles(List.of("All India")).build()));

        mockMvc.perform(get("/api/recharge/operators").with(authentication(adminAuth)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value("JIO"));

        CaregiverConsent consent = new CaregiverConsent();
        consent.setId(12L);
        when(consentService.getActiveConsentsForPatient(10L, 99L)).thenReturn(List.of(consent));
        when(consentService.revokeConsent(12L, 1L)).thenReturn(consent);

        mockMvc.perform(get("/api/healthcare/caregiver-consent").param("patientId", "99")
                        .with(authentication(adminAuth)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(12));

        mockMvc.perform(delete("/api/healthcare/caregiver-consent/12")
                        .with(authentication(adminAuth)).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(12));

        Referral ref = new Referral();
        ref.setId(7L);
        ref.setStatus("APPOINTMENT_BOOKED");
        when(referralService.markAppointmentBooked(eq(7L), any())).thenReturn(ref);
        when(referralService.updateOutcome(eq(7L), any(), any(), eq("COMPLETED"))).thenReturn(ref);

        mockMvc.perform(put("/api/healthcare/referrals/7/accept")
                        .with(authentication(adminAuth)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(7));

        mockMvc.perform(put("/api/healthcare/referrals/7/complete")
                        .with(authentication(adminAuth)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(7));

        AppointmentNoShow ns = new AppointmentNoShow();
        ns.setId(8L);
        ns.setFeeWaived(true);
        when(noShowService.waiveFee(8L, 1L, "Emergency")).thenReturn(ns);

        mockMvc.perform(put("/api/healthcare/no-shows/8/excuse")
                        .with(authentication(adminAuth)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Emergency\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.feeWaived").value(true));
    }
}
