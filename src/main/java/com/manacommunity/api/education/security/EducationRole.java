package com.manacommunity.api.education.security;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static com.manacommunity.api.education.security.EducationPermission.*;

/**
 * The staff role catalogue: 17 roles plus the two legacy codes already stored in {@code education_institution_members}
 * (FINANCE_OFFICER and STAFF). Students and guardians are not roles: they are linked to student records.
 *
 * <p>{@link #legacyAlias} is the older role the pre-existing modules (finance, library, hostel, transport, fees) still check by name; a
 * member's stored primary role is kept equal to the strongest alias of their roles so those modules keep working unchanged.
 * Default permissions reproduce what each legacy role could already do.
 */
public enum EducationRole {
    OWNER("Owner", "Full control of the institution.", "OWNER", true, EnumSet.allOf(EducationPermission.class)),
    PRINCIPAL("Principal", "Head of the institution; full control.", "PRINCIPAL", true, EnumSet.allOf(EducationPermission.class)),
    ADMIN("Administrator", "Runs the institution day to day; full control.", "ADMIN", true, EnumSet.allOf(EducationPermission.class)),

    COORDINATOR("Coordinator / HOD", "Academic coordinator or head of department: sees every section, handles discipline and approvals.", "TEACHER", false,
            EnumSet.of(STUDENTS_VIEW, ATTENDANCE_MARK, ATTENDANCE_REQUEST_CORRECTION, ATTENDANCE_APPROVE, MARKS_ENTER, REPORTS_ACADEMIC, ACADEMIC_VIEW_ALL,
                    DISCIPLINE_REPORT, DISCIPLINE_MANAGE, PTM_HOST, COMPLAINTS_MANAGE, HOUSES_AWARD, HOUSES_STAFF_VIEW, HOUSES_MANAGE,
                    DOCUMENTS_TEMPLATES_READ, PROCUREMENT_REQUEST, DASHBOARD_VIEW)),
    ACCOUNTANT("Accountant", "Fees, finance reports and purchasing.", "FINANCE_OFFICER", false,
            EnumSet.of(FEES_VIEW, FEES_MANAGE, REPORTS_FINANCE, DASHBOARD_FINANCE, VENDORS_MANAGE, PROCUREMENT_ORDER, PROCUREMENT_RECEIVE, ASSETS_MANAGE,
                    PROCUREMENT_REQUEST)),
    ADMISSIONS_OFFICER("Admissions officer", "Enquiries, entrance tests, interviews and admission documents.", "STAFF", false,
            EnumSet.of(STUDENTS_VIEW, ADMISSIONS_MANAGE, DOCUMENTS_TEMPLATES_READ, PROCUREMENT_REQUEST, DASHBOARD_VIEW)),
    EXAM_CONTROLLER("Exam controller", "Examination schedules, marks and results across all sections.", "TEACHER", false,
            EnumSet.of(STUDENTS_VIEW, EXAMS_MANAGE, MARKS_ENTER, REPORTS_ACADEMIC, ACADEMIC_VIEW_ALL, PROCUREMENT_REQUEST, DASHBOARD_VIEW)),
    CLASS_TEACHER("Class teacher", "Teacher in charge of a section; gets that section's students without a course allocation.", "TEACHER", false,
            EnumSet.of(STUDENTS_VIEW, ATTENDANCE_MARK, ATTENDANCE_REQUEST_CORRECTION, MARKS_ENTER, REPORTS_ACADEMIC, DISCIPLINE_REPORT, PTM_HOST, HOUSES_AWARD,
                    HOUSES_STAFF_VIEW, DOCUMENTS_TEMPLATES_READ, PROCUREMENT_REQUEST)),
    TEACHER("Subject teacher", "Teaches allocated sections and courses.", "TEACHER", false,
            EnumSet.of(STUDENTS_VIEW, ATTENDANCE_MARK, ATTENDANCE_REQUEST_CORRECTION, MARKS_ENTER, REPORTS_ACADEMIC, DISCIPLINE_REPORT, PTM_HOST, HOUSES_AWARD,
                    HOUSES_STAFF_VIEW, DOCUMENTS_TEMPLATES_READ, PROCUREMENT_REQUEST)),
    LIBRARIAN("Librarian", "Books, loans, fines and reservations.", "LIBRARIAN", false, EnumSet.of(LIBRARY_MANAGE, PROCUREMENT_REQUEST)),
    WARDEN("Hostel warden", "Hostel residents, roll call and mess.", "WARDEN", false, EnumSet.of(HOSTEL_MANAGE, PROCUREMENT_REQUEST)),
    TRANSPORT_MANAGER("Transport manager", "Vehicles, routes, maintenance and fuel.", "TRANSPORT_MANAGER", false, EnumSet.of(TRANSPORT_MANAGE, PROCUREMENT_REQUEST)),
    NURSE("Nurse", "Health room visits, injuries and check-ups.", "STAFF", false, EnumSet.of(STUDENTS_VIEW, HEALTH_WRITE, HEALTH_READ_ALL, PROCUREMENT_REQUEST)),
    COUNSELLOR("Counsellor", "Student welfare: discipline reports and meetings across sections.", "STAFF", false,
            EnumSet.of(STUDENTS_VIEW, DISCIPLINE_REPORT, ACADEMIC_VIEW_ALL, PTM_HOST, PROCUREMENT_REQUEST)),
    FRONT_DESK("Front desk", "Reception: student look-ups and complaints.", "STAFF", false, EnumSet.of(STUDENTS_VIEW, COMPLAINTS_MANAGE, PROCUREMENT_REQUEST)),
    STORE_MANAGER("Store manager", "Stock, goods received, vendors and assets.", "STAFF", false,
            EnumSet.of(PROCUREMENT_REQUEST, PROCUREMENT_RECEIVE, VENDORS_MANAGE, ASSETS_MANAGE)),
    HR_MANAGER("HR manager", "Staff records and the HR link.", "STAFF", false, EnumSet.of(PROCUREMENT_REQUEST, DASHBOARD_VIEW)),

    // Legacy codes already present in the members table.
    FINANCE_OFFICER("Finance officer (legacy)", "Same as Accountant; kept for existing members.", "FINANCE_OFFICER", false, ACCOUNTANT.defaults()),
    STAFF("Staff (generic)", "Generic staff: health room, assets and goods received, as before.", "STAFF", false,
            EnumSet.of(HEALTH_READ_ALL, HEALTH_WRITE, ASSETS_MANAGE, PROCUREMENT_RECEIVE, HOUSES_STAFF_VIEW, DOCUMENTS_TEMPLATES_READ, PROCUREMENT_REQUEST));

    /** Strongest first: the stored primary role is the first of these that one of the member's roles maps to. */
    private static final List<String> LEGACY_RANK = List.of("OWNER", "ADMIN", "PRINCIPAL", "FINANCE_OFFICER", "TRANSPORT_MANAGER", "LIBRARIAN", "WARDEN", "TEACHER", "STAFF");

    private final String title;
    private final String description;
    private final String legacyAlias;
    private final boolean administrator;
    private final Set<EducationPermission> defaults;

    EducationRole(String title, String description, String legacyAlias, boolean administrator, Set<EducationPermission> defaults) {
        this.title = title;
        this.description = description;
        this.legacyAlias = legacyAlias;
        this.administrator = administrator;
        this.defaults = defaults;
    }

    public String title() {
        return title;
    }

    public String description() {
        return description;
    }

    public String legacyAlias() {
        return legacyAlias;
    }

    /** OWNER, PRINCIPAL and ADMIN: always every permission, and not editable, so nobody can lock the institution out. */
    public boolean administrator() {
        return administrator;
    }

    public Set<EducationPermission> defaults() {
        Set<EducationPermission> copy = EnumSet.noneOf(EducationPermission.class);
        copy.addAll(defaults);
        return copy;
    }

    public static Optional<EducationRole> parse(String code) {
        if (code == null) return Optional.empty();
        return Arrays.stream(values()).filter(r -> r.name().equalsIgnoreCase(code.trim())).findFirst();
    }

    /** The stored primary (legacy-compatible) role for a set of roles. */
    public static String primaryLegacyRole(Set<EducationRole> roles) {
        for (String candidate : LEGACY_RANK) {
            if (roles.stream().anyMatch(r -> r.legacyAlias.equals(candidate))) return candidate;
        }
        return "STAFF";
    }

    public static boolean isAdministratorCode(String code) {
        return parse(code).map(EducationRole::administrator).orElse(false);
    }
}
