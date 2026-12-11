package com.manacommunity.api.security;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.user.security.UserPrincipal;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.TypedQuery;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerMapping;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Event and sports records can only be changed from their own society. */
class RecordSocietyGuardTest {

    private final EntityManagerFactory factory = mock(EntityManagerFactory.class);
    private final EntityManager entities = mock(EntityManager.class);

    @AfterEach
    void signOut() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void anotherSocietysAdminCannotChangeATask() {
        recordBelongsTo(8L);
        signIn(7L, "ROLE_ADMIN");

        assertThatThrownBy(() -> request("PUT", "/api/events/tasks/{id}/toggle", "id"))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void theSocietysOwnAdminCan() {
        recordBelongsTo(7L);
        signIn(7L, "ROLE_ADMIN");

        assertThat(request("DELETE", "/api/events/tasks/{id}", "id")).isTrue();
    }

    @Test
    void readingAndPlatformAdministratorsAreNotBlocked() {
        recordBelongsTo(8L);
        signIn(7L, "ROLE_ADMIN");
        assertThat(request("GET", "/api/events/tasks/{id}", "id")).isTrue();

        signIn(7L, "ROLE_SUPER_ADMIN");
        assertThat(request("DELETE", "/api/events/tasks/{id}", "id")).isTrue();
    }

    @Test
    void aPartnerSocietyCanScoreASharedTournamentButNoOtherCan() {
        recordBelongsTo(8L);
        partnersOfTheHost(7L);

        signIn(7L, "ROLE_SPORTS_REFEREE");
        assertThat(request("POST", "/api/tournament/match/{matchId}/ball", "matchId")).isTrue();

        signIn(9L, "ROLE_SPORTS_REFEREE");
        assertThatThrownBy(() -> request("POST", "/api/tournament/match/{matchId}/ball", "matchId"))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void residentsCanStillRegisterAndInvitedSocietiesCanStillAnswer() {
        assertThat(RecordSocietyGuard.ruleFor("/api/v1/events/{id}/register")).isNull();
        assertThat(RecordSocietyGuard.ruleFor("/api/events/pooja-schedules/{scheduleId}/reserve")).isNull();
        assertThat(RecordSocietyGuard.ruleFor("/api/events/programs/{programId}/registrations")).isNull();
        assertThat(RecordSocietyGuard.ruleFor("/api/sports/matches/{matchId}/photos")).isNull();
        assertThat(RecordSocietyGuard.ruleFor("/api/tournaments/{tournamentId}/federation/respond")).isNull();
        assertThat(RecordSocietyGuard.ruleFor("/api/tournament/{configId}/seed-knockout")).isNotNull();
        assertThat(RecordSocietyGuard.ruleFor("/api/v1/events/{id}")).isNotNull();
    }

    @Test
    void aNeighbourCannotCheckSomeoneElseInButStaffCan() {
        signIn(7L, "ROLE_USER");
        assertThatThrownBy(() -> AccessRules.requireOwnerOrEventStaff(99L, 7L, "Volunteer"))
                .isInstanceOf(ResourceNotFoundException.class);
        AccessRules.requireOwnerOrEventStaff(1L, 7L, "Volunteer");

        signIn(7L, "ROLE_GUARD");
        AccessRules.requireOwnerOrEventStaff(99L, 7L, "Volunteer");
        assertThatThrownBy(() -> AccessRules.requireOwnerOrEventStaff(99L, 8L, "Volunteer"))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    private TypedQuery<Long> query(List<Long> result) {
        @SuppressWarnings("unchecked")
        TypedQuery<Long> query = mock(TypedQuery.class, RETURNS_SELF);
        doReturn(result).when(query).getResultList();
        return query;
    }

    private void recordBelongsTo(Long society) {
        when(factory.createEntityManager()).thenReturn(entities);
        TypedQuery<Long> record = query(List.of(society));
        when(entities.createQuery(anyString(), eq(Long.class))).thenReturn(record);
    }

    private void partnersOfTheHost(Long... societies) {
        TypedQuery<Long> partners = query(Arrays.asList(societies));
        when(entities.createQuery(contains("InterCommunityTournamentLink"), eq(Long.class))).thenReturn(partners);
    }

    private boolean request(String method, String pattern, String variable) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, pattern);
        request.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, pattern);
        request.setAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE, Map.of(variable, "5"));
        return new RecordSocietyGuard(factory).preHandle(request, new MockHttpServletResponse(), new Object());
    }

    private static void signIn(Long communityId, String role) {
        UserPrincipal user = mock(UserPrincipal.class);
        when(user.getId()).thenReturn(1L);
        when(user.getCommunityId()).thenReturn(communityId);
        doReturn(List.of(new SimpleGrantedAuthority(role))).when(user).getAuthorities();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, List.of(new SimpleGrantedAuthority(role))));
    }
}
