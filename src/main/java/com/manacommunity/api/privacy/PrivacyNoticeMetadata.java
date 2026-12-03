package com.manacommunity.api.privacy;

import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/** Shared, validated version and publication metadata for the privacy notice. */
@Component
public class PrivacyNoticeMetadata {
    private static final Pattern VERSION_PATTERN = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,19}");
    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");

    private final String version;
    private final String effectiveDate;
    private final String language;
    private final String officerName;
    private final String officerEmail;
    private final String officerAddress;
    private final String organizationName;
    private final Environment environment;

    public PrivacyNoticeMetadata(
            @Value("${app.privacy.notice-version:2026-10-13-v1}") String version,
            @Value("${app.privacy.notice-effective-date:2026-10-13}") String effectiveDate,
            @Value("${app.privacy.notice-language:en}") String language,
            @Value("${app.privacy.grievance-officer-name:}") String officerName,
            @Value("${app.privacy.dpo-email:}") String officerEmail,
            @Value("${app.privacy.grievance-officer-address:}") String officerAddress,
            @Value("${app.privacy.organization-name:}") String organizationName,
            Environment environment) {
        this.version = version;
        this.effectiveDate = effectiveDate;
        this.language = language;
        this.officerName = officerName;
        this.officerEmail = officerEmail;
        this.officerAddress = officerAddress;
        this.organizationName = organizationName;
        this.environment = environment;
    }

    @PostConstruct
    void validate() {
        if (version == null || !VERSION_PATTERN.matcher(version).matches()) {
            throw new IllegalStateException("app.privacy.notice-version must be 1–20 letters, digits, dots, underscores, or hyphens");
        }
        try {
            LocalDate.parse(effectiveDate);
        } catch (DateTimeParseException | NullPointerException ex) {
            throw new IllegalStateException("app.privacy.notice-effective-date must be an ISO date (yyyy-MM-dd)", ex);
        }
        if (version.matches("\\d{4}-\\d{2}-\\d{2}-.+") && !version.startsWith(effectiveDate + "-")) {
            throw new IllegalStateException("Date-prefixed app.privacy.notice-version must match app.privacy.notice-effective-date");
        }
        if (language == null || !language.matches("[a-z]{2}(-[A-Z]{2})?")) {
            throw new IllegalStateException("app.privacy.notice-language must be a language tag such as en or hi-IN");
        }
        if (environment.acceptsProfiles(Profiles.of("prod", "production")) && !hasCompleteGrievanceContact()) {
            throw new IllegalStateException("Production requires configured grievance officer name, monitored email, registered address, and organization name (app.privacy.grievance-officer-*)");
        }
    }

    public String getVersion() { return version; }
    public String getEffectiveDate() { return effectiveDate; }
    public String getLanguage() { return language; }
    public String getOfficerName() { return officerName; }
    public String getOfficerEmail() { return officerEmail; }
    public String getOfficerAddress() { return officerAddress; }
    public String getOrganizationName() { return organizationName; }

    public boolean hasCompleteGrievanceContact() {
        return nonBlank(officerName) && nonBlank(officerAddress) && nonBlank(organizationName)
                && officerEmail != null && EMAIL_PATTERN.matcher(officerEmail).matches();
    }

    public Map<String, Object> publicMetadata() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("version", version);
        result.put("effectiveDate", effectiveDate);
        result.put("language", language);
        result.put("reviewStatus", "DRAFT_PENDING_LEGAL_REVIEW");
        result.put("contactConfigured", hasCompleteGrievanceContact());
        return result;
    }

    private static boolean nonBlank(String value) {
        return value != null && !value.isBlank();
    }
}
