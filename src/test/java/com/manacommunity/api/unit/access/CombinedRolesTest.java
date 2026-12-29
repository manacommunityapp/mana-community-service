package com.manacommunity.api.unit.access;

import com.manacommunity.api.exception.ManaCommunityException;
import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.devices.controller.SmartDeviceController;
import com.manacommunity.api.food.entity.FoodCaterer;
import com.manacommunity.api.food.entity.FoodCateringQuotation;
import com.manacommunity.api.food.entity.FoodCateringRequest;
import com.manacommunity.api.food.repository.FoodCateringOrderRepository;
import com.manacommunity.api.food.repository.FoodCateringQuotationRepository;
import com.manacommunity.api.food.repository.FoodCateringRequestRepository;
import com.manacommunity.api.food.service.FoodCateringService;
import com.manacommunity.api.helpdesk.engine.HelpdeskAssignmentEngine;
import com.manacommunity.api.helpdesk.entity.Ticket;
import com.manacommunity.api.helpdesk.repository.TicketRepository;
import com.manacommunity.api.insurance.service.InsuranceAccess;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.service.impl.AdminServiceImpl;
import com.manacommunity.api.support.TestDataBuilder;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.service.LoggedInUserService;
import com.manacommunity.api.user.service.impl.AuthServiceImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Assigning a role always adds USER to it, so every check has to find a role among several. */
class CombinedRolesTest {

    private final Community own = Community.builder().id(1L).build();
    private final AppUserRepository users = mock(AppUserRepository.class);

    @ParameterizedTest
    @ValueSource(strings = {"ADMIN", "ADMIN, USER", "SUPER_ADMIN, USER"})
    void anAdministratorCannotBeSuspended(String role) {
        AppUser target = person(5L, role);
        when(users.findById(5L)).thenReturn(Optional.of(target));

        assertThatThrownBy(() -> admins().suspendMember(person(6L, "ADMIN"), 5L, "test"))
                .isInstanceOf(UnauthorizedActionException.class);
        assertThat(target.getIsActive()).isTrue();
        verify(users, never()).save(any());
    }

    @Test
    void aMemberCanStillBeSuspended() {
        AppUser target = person(5L, "MEMBER, USER");
        when(users.findById(5L)).thenReturn(Optional.of(target));

        admins().suspendMember(person(6L, "ADMIN, USER"), 5L, "test");

        assertThat(target.getIsActive()).isFalse();
    }

    @Test
    void failedSignInsUseTheAdministratorLimit() {
        AuthServiceImpl auth = mock(AuthServiceImpl.class, org.mockito.Mockito.CALLS_REAL_METHODS);

        assertThat(isAdmin(auth, "ADMIN")).isTrue();
        assertThat(isAdmin(auth, "ADMIN, USER")).isTrue();
        assertThat(isAdmin(auth, "COMMUNITY_ADMIN, USER")).isTrue();
        assertThat(isAdmin(auth, "SPORTS_ADMIN, USER")).isFalse();
        assertThat(isAdmin(auth, "USER")).isFalse();
        assertThat(isAdmin(auth, null)).isFalse();
    }

    @Test
    void insuranceAdministrators() {
        assertThatCode(() -> InsuranceAccess.requireAdmin(person(5L, "ADMIN, USER"))).doesNotThrowAnyException();
        assertThatThrownBy(() -> InsuranceAccess.requireAdmin(person(5L, "SPORTS_ADMIN, USER")))
                .isInstanceOf(ManaCommunityException.class);
        assertThat(InsuranceAccess.isAdmin(null)).isFalse();
    }

    @Test
    void ticketsGoToStaffWhoHoldAnotherRoleToo() {
        AppUser technician = person(5L, "TECHNICIAN, USER");
        when(users.findByCommunityIdAndIsActiveTrue(1L)).thenReturn(List.of(person(4L, "USER"), technician));
        HelpdeskAssignmentEngine engine = new HelpdeskAssignmentEngine(users, mock(TicketRepository.class));

        assertThat(engine.recommendAssignee(null, 1L)).contains(technician);
        assertThat(engine.autoAssign(new Ticket(), own, List.of())).isSameAs(technician);
    }

    @Test
    void ticketsAreNotGivenToResidents() {
        when(users.findByCommunityIdAndIsActiveTrue(1L)).thenReturn(List.of(person(4L, "MEMBER, USER")));
        HelpdeskAssignmentEngine engine = new HelpdeskAssignmentEngine(users, mock(TicketRepository.class));

        assertThat(engine.autoAssign(new Ticket(), own, List.of())).isNull();
    }

    @Test
    void onlyDeviceManagersMayChangeDevices() {
        assertThatCode(() -> manageDevices("FM, USER")).doesNotThrowAnyException();
        assertThatCode(() -> manageDevices("ADMIN, USER")).doesNotThrowAnyException();
        assertThatThrownBy(() -> manageDevices("MEMBER, USER")).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void anAdministratorMayAcceptACateringQuotation() {
        assertThatCode(() -> acceptQuotation("ADMIN, USER")).doesNotThrowAnyException();
        assertThatThrownBy(() -> acceptQuotation("MEMBER, USER")).isInstanceOf(IllegalStateException.class);
    }

    private void acceptQuotation(String role) {
        FoodCateringRequest request = new FoodCateringRequest();
        request.setUser(person(9L, "USER"));
        request.setCommunity(own);
        FoodCaterer caterer = new FoodCaterer();
        caterer.setId(3L);
        FoodCateringQuotation quotation = new FoodCateringQuotation();
        quotation.setCommunity(own);
        quotation.setRequest(request);
        quotation.setCaterer(caterer);
        FoodCateringQuotationRepository quotations = mock(FoodCateringQuotationRepository.class);
        when(quotations.findById(2L)).thenReturn(Optional.of(quotation));
        FoodCateringOrderRepository orders = mock(FoodCateringOrderRepository.class);
        when(orders.save(any())).thenAnswer(call -> call.getArgument(0));
        new FoodCateringService(null, null, mock(FoodCateringRequestRepository.class), quotations, orders)
                .acceptQuotation(1L, 2L, person(5L, role));
    }

    private void manageDevices(String role) {
        LoggedInUserService signedIn = mock(LoggedInUserService.class);
        when(signedIn.resolve(any())).thenReturn(person(5L, role));
        SmartDeviceController controller = mock(SmartDeviceController.class);
        ReflectionTestUtils.setField(controller, "loggedInUserService", signedIn);
        ReflectionTestUtils.invokeMethod(controller, SmartDeviceController.class, "assertFmOrAdmin",
                new Object[]{null});
    }

    private static boolean isAdmin(AuthServiceImpl auth, String role) {
        AppUser user = AppUser.builder().id(5L).role(role).build();
        return Boolean.TRUE.equals(ReflectionTestUtils.invokeMethod(auth, AuthServiceImpl.class, "isAdmin", user));
    }

    private AdminServiceImpl admins() {
        return new AdminServiceImpl(users, null, null, null, null, null, null);
    }

    private AppUser person(Long id, String role) {
        AppUser user = TestDataBuilder.appUser(id, "p" + id + "@example.test", role);
        user.setCommunity(own);
        user.setIsActive(true);
        return user;
    }
}
