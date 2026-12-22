package com.manacommunity.api.unit.service;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.service.PermissionCheckService;
import com.manacommunity.api.security.AuditService;
import com.manacommunity.api.security.AuditAction;
import com.manacommunity.api.security.AuditModule;
import com.manacommunity.api.parking.controller.ParkingSessionController;
import com.manacommunity.api.parking.entity.ParkingSession;
import com.manacommunity.api.parking.entity.ParkingSlot;
import com.manacommunity.api.parking.repository.ParkingSessionRepository;
import com.manacommunity.api.parking.repository.ParkingSlotBookingRepository;
import com.manacommunity.api.parking.repository.ParkingSlotRepository;
import com.manacommunity.api.parking.service.ParkingSessionService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class ParkingSessionScopeTest {

    private final ParkingSessionService sessions = mock(ParkingSessionService.class);
    private final LoggedInUserService users = mock(LoggedInUserService.class);
    private final UserPrincipal principal = mock(UserPrincipal.class);
    private final PermissionCheckService permissions = mock(PermissionCheckService.class);
    private final ParkingSessionController controller = new ParkingSessionController(sessions, users, permissions);

    private void caller(boolean staffRole) {
        AppUser user = mock(AppUser.class);
        Community community = mock(Community.class);
        when(community.getId()).thenReturn(10L);
        when(user.getCommunity()).thenReturn(community);
        when(user.hasRole("SECURITY")).thenReturn(staffRole);
        when(users.resolve(principal)).thenReturn(user);
    }

    @Test
    void crossCommunitySessionOperationsAndBookingsAreRejected() {
        caller(true);
        ParkingSessionController.CheckInRequest checkIn = new ParkingSessionController.CheckInRequest();
        checkIn.setCommunityId(20L);
        ParkingSessionController.SlotBookingRequest booking = new ParkingSessionController.SlotBookingRequest();
        booking.setCommunityId(20L);

        assertThatThrownBy(() -> controller.checkIn(checkIn, principal))
                .isInstanceOf(UnauthorizedActionException.class);
        assertThatThrownBy(() -> controller.checkOut(1L, 20L, principal))
                .isInstanceOf(UnauthorizedActionException.class);
        assertThatThrownBy(() -> controller.getActiveSessions(20L, principal))
                .isInstanceOf(UnauthorizedActionException.class);
        assertThatThrownBy(() -> controller.getActiveSessionSummaries(20L, principal))
                .isInstanceOf(UnauthorizedActionException.class);
        assertThatThrownBy(() -> controller.bookVisitorParking(booking, principal))
                .isInstanceOf(UnauthorizedActionException.class);
        verifyNoInteractions(sessions);
    }

    @Test
    void residentsCannotAccessStaffSessionRegister() {
        caller(false);
        assertThatThrownBy(() -> controller.getActiveSessions(10L, principal))
                .isInstanceOf(UnauthorizedActionException.class);
        assertThatThrownBy(() -> controller.checkOut(1L, 10L, principal))
                .isInstanceOf(UnauthorizedActionException.class);
        verifyNoInteractions(sessions);
    }

    @Test
    void ownCommunityStaffCanReadSummary() {
        caller(true);
        when(sessions.getActiveSessions(10L)).thenReturn(List.of());
        controller.getActiveSessionSummaries(10L, principal);
        verify(sessions).getActiveSessions(10L);
        verify(permissions).requireAnyPermission(principal, "View Parking");
    }

    @Test
    void foreignParkingSlotCannotBeAttachedToSession() {
        ParkingSessionRepository sessionRepo = mock(ParkingSessionRepository.class);
        ParkingSlotRepository slots = mock(ParkingSlotRepository.class);
        ParkingSessionService service = new ParkingSessionService(sessionRepo,
                mock(ParkingSlotBookingRepository.class), slots, mock(EntityManager.class), mock(AuditService.class));
        Community foreign = mock(Community.class);
        when(foreign.getId()).thenReturn(20L);
        ParkingSlot slot = ParkingSlot.builder().id(2L).community(foreign).build();
        when(slots.findById(2L)).thenReturn(Optional.of(slot));

        assertThatThrownBy(() -> service.checkIn(10L, 2L, "TEST-001", ParkingSession.SessionType.VISITOR, 1L))
                .isInstanceOf(ResourceNotFoundException.class);
        verifyNoInteractions(sessionRepo);
    }
    @Test
    void matchingActiveSessionIsReusedOnCheckInRetry() {
        ParkingSessionRepository sessionRepo = mock(ParkingSessionRepository.class);
        EntityManager em = mock(EntityManager.class);
        Community community = mock(Community.class);
        when(em.find(Community.class, 10L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(community);
        ParkingSession active = ParkingSession.builder().id(3L).community(community)
                .vehicleNumber("TEST001").sessionType(ParkingSession.SessionType.VISITOR).build();
        when(sessionRepo.findTopByCommunityIdAndVehicleNumberAndExitTimeIsNullOrderByEntryTimeDesc(10L, "TEST001"))
                .thenReturn(Optional.of(active));
        ParkingSessionService service = new ParkingSessionService(sessionRepo,
                mock(ParkingSlotBookingRepository.class), mock(ParkingSlotRepository.class), em, mock(AuditService.class));

        assertThat(service.checkIn(10L, null, "test 001", ParkingSession.SessionType.VISITOR, 1L))
                .isSameAs(active);
        verify(sessionRepo, never()).save(any(ParkingSession.class));
    }
    @Test
    void parkingEntryRecordsRequiredAuditForNewSession() {
        ParkingSessionRepository sessionRepo = mock(ParkingSessionRepository.class);
        EntityManager em = mock(EntityManager.class);
        AuditService audit = mock(AuditService.class);
        Community community = mock(Community.class);
        when(em.find(Community.class, 10L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(community);
        when(sessionRepo.findTopByCommunityIdAndVehicleNumberAndExitTimeIsNullOrderByEntryTimeDesc(10L, "TEST001"))
                .thenReturn(Optional.empty());
        when(sessionRepo.save(any(ParkingSession.class))).thenAnswer(invocation -> {
            ParkingSession saved = invocation.getArgument(0);
            saved.setId(4L);
            return saved;
        });
        ParkingSessionService service = new ParkingSessionService(sessionRepo,
                mock(ParkingSlotBookingRepository.class), mock(ParkingSlotRepository.class), em, audit);
        service.checkIn(10L, null, "TEST001", ParkingSession.SessionType.VISITOR, 1L);
        verify(audit).recordRequired(AuditAction.PARKING_SESSION_CHECKED_IN, AuditModule.PARKING,
                "ParkingSession", "4", null, "{\"communityId\":10}");
    }
}
