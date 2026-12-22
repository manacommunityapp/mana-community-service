package com.manacommunity.api.homeservices.service;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.homeservices.dto.StaffAttendanceRequest;
import com.manacommunity.api.homeservices.dto.StaffAttendanceResponse;
import com.manacommunity.api.homeservices.model.DomesticStaff;
import com.manacommunity.api.homeservices.model.StaffAttendance;
import com.manacommunity.api.homeservices.repository.DomesticStaffRepository;
import com.manacommunity.api.notification.dto.SmsOtpRequest;
import com.manacommunity.api.notification.dto.SmsOtpResponse;
import com.manacommunity.api.notification.dto.SmsOtpVerifyRequest;
import com.manacommunity.api.notification.enums.OtpPurpose;
import com.manacommunity.api.notification.service.SmsOtpService;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Map;

/**
 * Domestic staff entry at the gate by a one-time code sent to the staff member's own phone
 * (Mana Gate). The code is sent, rate-limited, expired and attempt-capped by SmsOtpService;
 * a correct code records the check-in, which tells the households the staff member works for.
 */
@Service
@RequiredArgsConstructor
public class StaffGateOtpService {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    private final DomesticStaffRepository staffRepository;
    private final SmsOtpService smsOtpService;
    private final StaffAttendanceService attendanceService;

    private DomesticStaff staffInGuardsSociety(Long staffId, AppUser guard) {
        DomesticStaff staff = staffRepository.findById(staffId)
                .orElseThrow(() -> new ResourceNotFoundException("Staff", staffId));
        Long guardCommunity = guard.getCommunity() != null ? guard.getCommunity().getId() : null;
        if (guardCommunity == null || staff.getCommunity() == null || !guardCommunity.equals(staff.getCommunity().getId())) {
            throw new ResourceNotFoundException("Staff", staffId);
        }
        if (staff.getPhone() == null || staff.getPhone().isBlank()) {
            throw new IllegalStateException("This staff member has no phone number on record. Ask the office to add it.");
        }
        return staff;
    }

    @Transactional
    public Map<String, Object> requestOtp(Long staffId, AppUser guard) {
        DomesticStaff staff = staffInGuardsSociety(staffId, guard);
        SmsOtpRequest req = new SmsOtpRequest();
        req.setPhoneNumber(staff.getPhone());
        req.setPurpose(OtpPurpose.STAFF_GATE_ENTRY);
        SmsOtpResponse sent = smsOtpService.sendOtp(req, null);
        return Map.of(
                "message", "A code was sent to " + staff.getName() + "'s phone.",
                "maskedPhone", sent.getMaskedPhone() != null ? sent.getMaskedPhone() : "");
    }

    @Transactional
    public StaffAttendanceResponse verifyOtp(Long staffId, String otp, String gate, AppUser guard) {
        DomesticStaff staff = staffInGuardsSociety(staffId, guard);
        if (otp == null || otp.isBlank()) throw new IllegalArgumentException("Enter the code from the staff member's phone.");
        SmsOtpVerifyRequest req = new SmsOtpVerifyRequest();
        req.setPhoneNumber(staff.getPhone());
        req.setOtp(otp.trim());
        req.setPurpose(OtpPurpose.STAFF_GATE_ENTRY);
        smsOtpService.verifyOtp(req); // throws on a wrong, expired or over-tried code

        StaffAttendanceRequest entry = new StaffAttendanceRequest();
        entry.setStaffId(staff.getId());
        entry.setDate(LocalDate.now(IST));
        entry.setStatus(StaffAttendance.AttendanceStatus.CHECKED_IN);
        entry.setCheckInTime(LocalTime.now(IST).withNano(0));
        entry.setCheckInGate(gate);
        return attendanceService.markAttendance(entry, guard);
    }
}
