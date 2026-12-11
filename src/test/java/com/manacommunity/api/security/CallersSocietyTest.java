package com.manacommunity.api.security;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.transaction.controller.TransactionCoreController;
import com.manacommunity.api.user.security.UserPrincipal;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The checks a service makes against whoever is signed in. */
class CallersSocietyTest {

    @AfterEach
    void signOut() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void anAdminReachesOnlyTheirOwnSocietysRecords() {
        signIn(1L, 7L, "ROLE_ADMIN");

        assertThatCode(() -> AccessRules.requireCallersSociety(7L, "Budget")).doesNotThrowAnyException();
        assertThatThrownBy(() -> AccessRules.requireCallersSociety(8L, "Budget"))
                .isInstanceOf(ResourceNotFoundException.class);
        // A record that names no society is not anyone's to change.
        assertThatThrownBy(() -> AccessRules.requireCallersSociety(null, "Budget"))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void aPlatformAdministratorReachesEverySociety() {
        signIn(1L, 7L, "ROLE_SUPER_ADMIN");

        assertThatCode(() -> AccessRules.requireCallersSociety(8L, "Budget")).doesNotThrowAnyException();
    }

    @Test
    void workNobodySignedInForIsNotBlocked() {
        assertThatCode(() -> AccessRules.requireCallersSociety(8L, "Budget")).doesNotThrowAnyException();
    }

    @Test
    void somethingOwnedCanBeChangedByItsOwnerOrTheirOffice() {
        signIn(5L, 7L, "ROLE_USER");
        assertThatCode(() -> AccessRules.requireOwnerOrOffice(5L, 7L, "Plan")).doesNotThrowAnyException();
        assertThatThrownBy(() -> AccessRules.requireOwnerOrOffice(6L, 7L, "Plan"))
                .as("a neighbour").isInstanceOf(ResourceNotFoundException.class);

        signIn(9L, 7L, "ROLE_ADMIN");
        assertThatCode(() -> AccessRules.requireOwnerOrOffice(6L, 7L, "Plan")).doesNotThrowAnyException();

        signIn(9L, 8L, "ROLE_ADMIN");
        assertThatThrownBy(() -> AccessRules.requireOwnerOrOffice(6L, 7L, "Plan"))
                .as("another society's office").isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void theCentralTransactionCallsAreForThePlatformAdministrator() {
        assertThat(TransactionCoreController.class.getAnnotation(PreAuthorize.class).value())
                .isEqualTo("hasRole('SUPER_ADMIN')");
    }

    private static void signIn(Long userId, Long communityId, String role) {
        UserPrincipal principal = mock(UserPrincipal.class);
        when(principal.getId()).thenReturn(userId);
        when(principal.getCommunityId()).thenReturn(communityId);
        doReturn(List.of(new SimpleGrantedAuthority(role))).when(principal).getAuthorities();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, List.of()));
    }
}
