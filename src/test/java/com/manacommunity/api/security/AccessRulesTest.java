package com.manacommunity.api.security;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccessRulesTest {

    private final AppUser admin = user("ADMIN", 7L);
    private final AppUser platformAdmin = user("SUPER_ADMIN", 7L);

    @Test
    void anAdminManagesPeopleOfTheirOwnSocietyOnly() {
        assertThatCode(() -> AccessRules.requireMayManage(admin, user("RESIDENT", 7L))).doesNotThrowAnyException();
        assertThatThrownBy(() -> AccessRules.requireMayManage(admin, user("RESIDENT", 8L)))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> AccessRules.requireMayManage(admin, null))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void anAdminCannotTouchAPlatformAdministrator() {
        assertThatThrownBy(() -> AccessRules.requireMayManage(admin, platformAdmin))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void aPlatformAdministratorManagesAnyone() {
        assertThatCode(() -> AccessRules.requireMayManage(platformAdmin, user("RESIDENT", 8L))).doesNotThrowAnyException();
        assertThatCode(() -> AccessRules.requireMayGrant(platformAdmin, List.of("SUPER_ADMIN"))).doesNotThrowAnyException();
    }

    @Test
    void noOtherAdminCanHandOutThePlatformRoleHoweverItIsWritten() {
        for (String asked : List.of("SUPER_ADMIN", "super_admin", "Super Admin", "ROLE_SUPER_ADMIN", "SUPERADMIN",
                "USER, SUPER_ADMIN")) {
            assertThatThrownBy(() -> AccessRules.requireMayGrant(admin, List.of(asked)))
                    .as(asked)
                    .isInstanceOf(UnauthorizedActionException.class);
        }
    }

    @Test
    void ordinaryRolesCanStillBeGiven() {
        assertThatCode(() -> AccessRules.requireMayGrant(admin,
                java.util.Arrays.asList("ADMIN", "COMMUNITY_ADMIN", "SPORTS_ADMIN", "resident", null)))
                .doesNotThrowAnyException();
    }

    private static AppUser user(String role, long societyId) {
        AppUser user = new AppUser();
        user.setRole(role);
        Community society = new Community();
        society.setId(societyId);
        user.setCommunity(society);
        return user;
    }
}
