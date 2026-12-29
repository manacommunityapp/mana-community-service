package com.manacommunity.api.access.biometric.engine;

import com.manacommunity.api.access.biometric.BiometricEnums.*;
import com.manacommunity.api.access.biometric.BiometricTurnstile;
import com.manacommunity.api.access.biometric.BiometricUserEnrollment;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Optional;

@Component
public class TurnstileAccessRuleEngine {

    private static final BigDecimal MIN_MATCH_CONFIDENCE = new BigDecimal("0.80");
    private static final BigDecimal MIN_LIVENESS_SCORE = new BigDecimal("0.75");
    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("HH:mm");

    public RuleEvaluation evaluate(
            BiometricTurnstile turnstile,
            Optional<BiometricUserEnrollment> enrollmentOpt,
            BigDecimal confidenceScore,
            LocalDateTime checkTime) {
        return evaluate(turnstile, enrollmentOpt, confidenceScore, null, checkTime);
    }

    public RuleEvaluation evaluate(
            BiometricTurnstile turnstile,
            Optional<BiometricUserEnrollment> enrollmentOpt,
            BigDecimal confidenceScore,
            BigDecimal livenessScore,
            LocalDateTime checkTime) {

        // 1. Turnstile status check (Lockdown mode)
        if (turnstile.getStatus() == TurnstileStatus.LOCKDOWN) {
            // Emergency bypass still requires a live, enrolled guard match and a
            // liveness result. Lockdown must not bypass revocation or spoof checks.
            boolean verifiedGuard = enrollmentOpt.isPresent()
                    && enrollmentOpt.get().getPersonType() == BiometricPersonType.SECURITY_GUARD
                    && enrollmentOpt.get().getEnrollmentStatus() == EnrollmentStatus.ENROLLED
                    && (enrollmentOpt.get().getExpirationDate() == null
                        || !checkTime.isAfter(enrollmentOpt.get().getExpirationDate()))
                    && confidenceScore != null
                    && confidenceScore.compareTo(MIN_MATCH_CONFIDENCE) >= 0
                    && livenessScore != null
                    && livenessScore.compareTo(MIN_LIVENESS_SCORE) >= 0;
            if (verifiedGuard) {
                return new RuleEvaluation(AccessDecision.GRANTED_OPEN, true, "Emergency Security Bypass");
            }
            return new RuleEvaluation(AccessDecision.DENIED_LOCKDOWN, false, "Turnstile is in security lockdown");
        }

        // 2. Anti-spoofing liveness check (reject printed photos / phone screen replays)
        if (livenessScore == null || livenessScore.compareTo(MIN_LIVENESS_SCORE) < 0) {
            return new RuleEvaluation(AccessDecision.DENIED_UNENROLLED, false,
                    "Anti-spoofing liveness is missing or failed (" + livenessScore + " < " + MIN_LIVENESS_SCORE + ")");
        }

        // 3. Confidence check
        if (confidenceScore == null || confidenceScore.compareTo(MIN_MATCH_CONFIDENCE) < 0) {
            return new RuleEvaluation(AccessDecision.DENIED_UNENROLLED, false, "Low match confidence: " + confidenceScore);
        }

        // 3. Enrollment existence
        if (enrollmentOpt.isEmpty()) {
            return new RuleEvaluation(AccessDecision.DENIED_UNENROLLED, false, "No biometric enrollment matched");
        }

        BiometricUserEnrollment enrollment = enrollmentOpt.get();

        // 4. Enrollment status (revocation/expiry)
        if (enrollment.getEnrollmentStatus() != EnrollmentStatus.ENROLLED) {
            return new RuleEvaluation(AccessDecision.DENIED_REVOKED, false, "Biometric enrollment revoked");
        }

        if (enrollment.getExpirationDate() != null && checkTime.isAfter(enrollment.getExpirationDate())) {
            return new RuleEvaluation(AccessDecision.DENIED_REVOKED, false, "Biometric pass expired on " + enrollment.getExpirationDate());
        }

        // 5. Domestic staff / Vendor allowed hours and day-of-week check
        if (enrollment.getPersonType() == BiometricPersonType.DOMESTIC_STAFF || enrollment.getPersonType() == BiometricPersonType.VENDOR_WORKER) {
            LocalTime time = checkTime.toLocalTime();
            if (!isWithinTimeWindow(time, enrollment.getTimeWindowStart(), enrollment.getTimeWindowEnd())) {
                return new RuleEvaluation(AccessDecision.DENIED_OUTSIDE_HOURS, false,
                        "Staff access not permitted at " + time + " (Allowed: " + enrollment.getTimeWindowStart() + " - " + enrollment.getTimeWindowEnd() + ")");
            }

            DayOfWeek day = checkTime.getDayOfWeek();
            if (!isDayAllowed(day, enrollment.getAllowedDays())) {
                return new RuleEvaluation(AccessDecision.DENIED_OUTSIDE_HOURS, false,
                        "Access not permitted on " + day.name());
            }
        }

        return new RuleEvaluation(AccessDecision.GRANTED_OPEN, true, "Access verified");
    }

    private boolean isWithinTimeWindow(LocalTime time, String startStr, String endStr) {
        if (startStr == null || startStr.isBlank() || endStr == null || endStr.isBlank()) return false;
        try {
            LocalTime start = LocalTime.parse(startStr, TIME_FORMATTER);
            LocalTime parsedEnd = LocalTime.parse(endStr, TIME_FORMATTER);
            LocalTime end = "23:59".equals(endStr.trim()) ? LocalTime.MAX : parsedEnd;
            if (start.equals(parsedEnd)) return false;
            if (start.isBefore(end)) return !time.isBefore(start) && !time.isAfter(end);
            return !time.isBefore(start) || !time.isAfter(end);
        } catch (Exception e) {
            return false;
        }
    }

    private boolean isDayAllowed(DayOfWeek day, String allowedDaysStr) {
        if (allowedDaysStr == null || allowedDaysStr.isBlank()) return false;
        String dayName = day.name();
        for (String token : allowedDaysStr.toUpperCase(java.util.Locale.ROOT).split("[,;|\\s]+")) {
            if (dayName.equals(token) || dayName.startsWith(token) && token.length() == 3) {
                return true;
            }
        }
        return false;
    }

    public record RuleEvaluation(AccessDecision decision, boolean unlockRelay, String reason) {}
}
