package com.manacommunity.api.education;

import com.manacommunity.api.education.security.EducationPermission;
import com.manacommunity.api.education.security.EducationRole;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;

import static com.manacommunity.api.education.security.EducationPermission.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins the default permission matrix. The legacy roles (TEACHER, FINANCE_OFFICER, LIBRARIAN, WARDEN, TRANSPORT_MANAGER, STAFF) were
 * already in use, so their defaults must reproduce what those roles could do before the permission layer existed; changing one of these
 * sets is a deliberate access change and should fail this test first.
 */
class EducationRoleDefaultsTest {

    @Test
    void thereAreSeventeenNamedStaffRolesPlusTheTwoLegacyCodes() {
        Set<EducationRole> named = EnumSet.allOf(EducationRole.class);
        named.remove(EducationRole.FINANCE_OFFICER);
        named.remove(EducationRole.STAFF);
        assertThat(named).hasSize(17);
    }

    @Test
    void ownerPrincipalAndAdminAlwaysHoldEveryPermission() {
        for (EducationRole r : new EducationRole[]{EducationRole.OWNER, EducationRole.PRINCIPAL, EducationRole.ADMIN}) {
            assertThat(r.administrator()).isTrue();
            assertThat(r.defaults()).containsExactlyInAnyOrder(EducationPermission.values());
        }
    }

    @Test
    void nobodyButAdministratorsHoldsThePermissionsThatControlAccess() {
        for (EducationRole r : EducationRole.values()) {
            if (r.administrator()) continue;
            assertThat(r.defaults()).as(r.name()).noneMatch(EducationPermission::adminOnly);
        }
    }

    @Test
    void legacyRolesKeepTheirPreviousReach() {
        assertThat(EducationRole.TEACHER.defaults()).containsExactlyInAnyOrder(STUDENTS_VIEW, ATTENDANCE_MARK, ATTENDANCE_REQUEST_CORRECTION, MARKS_ENTER, REPORTS_ACADEMIC,
                DISCIPLINE_REPORT, PTM_HOST, HOUSES_AWARD, HOUSES_STAFF_VIEW, DOCUMENTS_TEMPLATES_READ, PROCUREMENT_REQUEST);
        assertThat(EducationRole.LIBRARIAN.defaults()).containsExactlyInAnyOrder(LIBRARY_MANAGE, PROCUREMENT_REQUEST);
        assertThat(EducationRole.WARDEN.defaults()).containsExactlyInAnyOrder(HOSTEL_MANAGE, PROCUREMENT_REQUEST);
        assertThat(EducationRole.TRANSPORT_MANAGER.defaults()).containsExactlyInAnyOrder(TRANSPORT_MANAGE, PROCUREMENT_REQUEST);
        assertThat(EducationRole.STAFF.defaults()).containsExactlyInAnyOrder(HEALTH_READ_ALL, HEALTH_WRITE, ASSETS_MANAGE, PROCUREMENT_RECEIVE, HOUSES_STAFF_VIEW,
                DOCUMENTS_TEMPLATES_READ, PROCUREMENT_REQUEST);
        assertThat(EducationRole.FINANCE_OFFICER.defaults()).isEqualTo(EducationRole.ACCOUNTANT.defaults());
    }

    @Test
    void aTeacherCanNeverApproveOrIssueAnything() {
        assertThat(EducationRole.TEACHER.defaults()).doesNotContain(ATTENDANCE_APPROVE, PROCUREMENT_APPROVE, DOCUMENTS_ISSUE, DOCUMENTS_SIGN, DISCIPLINE_MANAGE,
                HOUSES_MANAGE, COMPLAINTS_MANAGE, FEES_MANAGE, ROLES_MANAGE);
    }

    @Test
    void theStoredPrimaryRoleIsTheStrongestLegacyAliasOfTheRoles() {
        assertThat(EducationRole.primaryLegacyRole(EnumSet.of(EducationRole.ACCOUNTANT, EducationRole.TEACHER))).isEqualTo("FINANCE_OFFICER");
        assertThat(EducationRole.primaryLegacyRole(EnumSet.of(EducationRole.NURSE))).isEqualTo("STAFF");
        assertThat(EducationRole.primaryLegacyRole(EnumSet.of(EducationRole.CLASS_TEACHER, EducationRole.COUNSELLOR))).isEqualTo("TEACHER");
        assertThat(EducationRole.primaryLegacyRole(EnumSet.of(EducationRole.OWNER, EducationRole.TEACHER))).isEqualTo("OWNER");
        assertThat(EducationRole.primaryLegacyRole(EnumSet.of(EducationRole.LIBRARIAN, EducationRole.TEACHER))).isEqualTo("LIBRARIAN");
        assertThat(EducationRole.primaryLegacyRole(EnumSet.noneOf(EducationRole.class))).isEqualTo("STAFF");
    }

    @Test
    void everyRoleMapsToALegacyRoleTheOlderModulesUnderstand() {
        Set<String> known = Set.of("OWNER", "ADMIN", "PRINCIPAL", "FINANCE_OFFICER", "TRANSPORT_MANAGER", "LIBRARIAN", "WARDEN", "TEACHER", "STAFF");
        assertThat(Arrays.stream(EducationRole.values()).map(EducationRole::legacyAlias)).allMatch(known::contains);
    }

    @Test
    void roleCodesParseCaseInsensitivelyAndRejectUnknownOnes() {
        assertThat(EducationRole.parse(" nurse ")).contains(EducationRole.NURSE);
        assertThat(EducationRole.parse("JANITOR")).isEmpty();
        assertThat(EducationRole.parse(null)).isEmpty();
    }
}
