package com.manacommunity.api.hrm;

import com.manacommunity.api.access.biometric.BiometricEnums.BiometricPersonType;
import com.manacommunity.api.hrm.entity.*;
import com.manacommunity.api.hrm.repository.HrAttendanceLogRepository;
import com.manacommunity.api.hrm.repository.HrEmployeeShiftRepository;
import com.manacommunity.api.hrm.repository.HrTimeGuardAnomalyRepository;
import com.manacommunity.api.hrm.service.TimeGuardEvaluatorService;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;

class TimeGuardEvaluatorServiceTest {

    HrTimeGuardAnomalyRepository anomalyRepo = mock(HrTimeGuardAnomalyRepository.class);
    HrAttendanceLogRepository logRepo = mock(HrAttendanceLogRepository.class);
    HrEmployeeShiftRepository shiftRepo = mock(HrEmployeeShiftRepository.class);

    TimeGuardEvaluatorService service = new TimeGuardEvaluatorService(anomalyRepo, null, logRepo, shiftRepo);

    @Test
    void flagsGeoJumpWhenSpeedExceedsThreshold() {
        HrOrganization org = HrOrganization.builder().id(10L).communityId(2L).build();
        HrEmployee emp = HrEmployee.builder().id(5L).organization(org).firstName("Ravi").lastName("Kumar").build();
        LocalDateTime now = LocalDateTime.of(2026, 12, 9, 10, 0);

        // Previous punch 10 minutes earlier ~111km away
        HrAttendanceLog prev = HrAttendanceLog.builder()
                .latitude(12.9716)
                .longitude(77.5946)
                .eventTime(now.minusMinutes(10))
                .build();
        when(logRepo.findTopByEmployeeIdOrderByEventTimeDesc(5L)).thenReturn(Optional.of(prev));
        when(shiftRepo.findByEmployeeIdAndShiftDate(5L, LocalDate.of(2026, 12, 9))).thenReturn(Optional.empty());
        when(anomalyRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        service.evaluateEmployeePunch(emp, "MOBILE_APP", 13.9716, 77.5946, now);

        verify(anomalyRepo).save(argThat(a -> "GEO_JUMP".equals(a.getAnomalyType()) && "CRITICAL".equals(a.getSeverity())));
    }

    @Test
    void flagsContractorQuotaExceededWithEstimatedLoss() {
        HrContractorAgency agency = HrContractorAgency.builder()
                .id(1L).organizationId(10L).communityId(2L)
                .agencyName("Apex Housekeeping").maxHeadcountQuota(10)
                .billingRatePerHour(BigDecimal.valueOf(200)).build();
        HrContractorWorker worker = HrContractorWorker.builder().id(99L).fullName("Suresh").build();
        when(anomalyRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        service.evaluateContractorQuota(agency, worker, 11, "GATE_1");

        verify(anomalyRepo).save(argThat(a ->
                "AGENCY_QUOTA_EXCEEDED".equals(a.getAnomalyType())
                        && a.getEstimatedLossAmount().compareTo(BigDecimal.valueOf(1600)) == 0));
    }

    @Test
    void flagsOffShiftAndLivenessFailures() {
        HrOrganization org = HrOrganization.builder().id(10L).communityId(2L).build();
        HrEmployee emp = HrEmployee.builder().id(7L).organization(org).firstName("Asha").build();
        HrShift shift = HrShift.builder().shiftName("Morning").startTime(LocalTime.of(9, 0)).endTime(LocalTime.of(17, 0)).build();
        HrEmployeeShift assigned = HrEmployeeShift.builder().employee(emp).shift(shift).shiftDate(LocalDate.of(2026, 12, 9)).build();
        when(shiftRepo.findByEmployeeIdAndShiftDate(7L, LocalDate.of(2026, 12, 9))).thenReturn(Optional.of(assigned));
        when(anomalyRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        service.evaluateEmployeePunch(emp, "MOBILE_APP", null, null, LocalDateTime.of(2026, 12, 9, 21, 0));
        verify(anomalyRepo).save(argThat(a -> "OFF_SHIFT_ATTEMPT".equals(a.getAnomalyType())));

        service.evaluateBiometricAttempt(10L, 2L, "Fake", BiometricPersonType.VENDOR_WORKER, null, "TS-1",
                BigDecimal.ZERO, BigDecimal.valueOf(0.20), false, true, null, null);
        verify(anomalyRepo).save(argThat(a -> "FACE_LIVENESS_FAILED".equals(a.getAnomalyType())));
    }
}
