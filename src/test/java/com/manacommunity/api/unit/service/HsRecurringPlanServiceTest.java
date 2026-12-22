package com.manacommunity.api.unit.service;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.homeservices.entity.HsRecurringPlan;
import com.manacommunity.api.homeservices.repository.HsRecurringPlanRepository;
import com.manacommunity.api.homeservices.service.HsBookingService;
import com.manacommunity.api.homeservices.service.HsRecurringPlanService;
import com.manacommunity.api.user.security.UserPrincipal;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@DisplayName("Recurring plans: only the owner pauses or cancels, and only from a state that allows it")
class HsRecurringPlanServiceTest {

    private final HsRecurringPlanRepository plans = mock(HsRecurringPlanRepository.class);
    private final HsRecurringPlanService service = new HsRecurringPlanService(plans, mock(HsBookingService.class));

    @AfterEach
    void signOut() {
        SecurityContextHolder.clearContext();
    }

    private static void signIn(long userId, long communityId) {
        UserPrincipal user = mock(UserPrincipal.class);
        when(user.getId()).thenReturn(userId);
        when(user.getCommunityId()).thenReturn(communityId);
        doReturn(List.of(new SimpleGrantedAuthority("ROLE_RESIDENT"))).when(user).getAuthorities();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, List.of(new SimpleGrantedAuthority("ROLE_RESIDENT"))));
    }

    private HsRecurringPlan plan(String status) {
        HsRecurringPlan plan = HsRecurringPlan.builder().id(5L).userId(200L).communityId(1L)
                .category("CLEANING").frequency("WEEKLY").status(status).build();
        when(plans.findById(5L)).thenReturn(Optional.of(plan));
        when(plans.save(any())).thenAnswer(i -> i.getArgument(0));
        return plan;
    }

    @Test
    @DisplayName("The owner pauses an active plan and cancels it")
    void ownerPausesAndCancels() {
        plan("ACTIVE");
        signIn(200L, 1L);
        assertThat(service.pause(5L).getStatus()).isEqualTo("PAUSED");
        assertThat(service.cancel(5L).getStatus()).isEqualTo("CANCELLED");
        assertThatThrownBy(() -> service.cancel(5L)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> service.pause(5L)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("Another resident cannot touch the plan, and an unknown plan is a bad request")
    void othersAreRefused() {
        HsRecurringPlan plan = plan("ACTIVE");
        signIn(201L, 1L);
        assertThatThrownBy(() -> service.pause(5L)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.cancel(5L)).isInstanceOf(ResourceNotFoundException.class);
        assertThat(plan.getStatus()).isEqualTo("ACTIVE");
        verify(plans, never()).save(any());
        assertThatThrownBy(() -> service.pause(6L)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Recurring-plan background booking job is retired (no @Scheduled method)")
    void scheduledJobIsRetired() {
        for (var method : HsRecurringPlanService.class.getDeclaredMethods()) {
            assertThat(method.getAnnotation(Scheduled.class)).isNull();
        }
    }
}
