package com.manacommunity.api.unit.sync;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.sync.GateOfflineDevice;
import com.manacommunity.api.sync.GateOfflineDeviceRepository;
import com.manacommunity.api.sync.GateTabletBlockedException;
import com.manacommunity.api.sync.GateTabletService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Gate tablet assignment")
class GateTabletServiceTest {

    @Mock private GateOfflineDeviceRepository deviceRepository;
    @Mock private com.manacommunity.api.user.repository.AppUserRepository users;
    @InjectMocks private GateTabletService service;

    private static GateOfflineDevice tablet(String id, String gate, boolean assigned) {
        return GateOfflineDevice.builder()
                .community(Community.builder().id(1L).build())
                .deviceId(id).gateName(gate).signingSecret("s")
                .gateAssignedAt(assigned ? LocalDateTime.now() : null)
                .build();
    }

    @Test
    @DisplayName("Two tablets at two gates record two different gates, whatever the app claims")
    void recordsEachTabletsOwnGate() {
        when(deviceRepository.findByCommunityIdAndDeviceId(1L, "a")).thenReturn(Optional.of(tablet("a", "North Gate", true)));
        when(deviceRepository.findByCommunityIdAndDeviceId(1L, "b")).thenReturn(Optional.of(tablet("b", "South Gate", true)));

        assertThat(service.resolveGate(1L, "a", "Main Gate")).isEqualTo("North Gate");
        assertThat(service.resolveGate(1L, "b", "Main Gate")).isEqualTo("South Gate");
    }

    @Test
    @DisplayName("A tablet with no assigned gate is recorded as unassigned, not as the gate it claims")
    void unassignedOrUnknownTablet() {
        when(deviceRepository.findByCommunityIdAndDeviceId(1L, "a")).thenReturn(Optional.of(tablet("a", "Main Gate", false)));
        when(deviceRepository.findByCommunityIdAndDeviceId(1L, "x")).thenReturn(Optional.empty());

        assertThat(service.resolveGate(1L, "a", "Main Gate")).isEqualTo(GateTabletService.UNASSIGNED);
        assertThat(service.resolveGate(1L, "x", "Main Gate")).isEqualTo(GateTabletService.UNASSIGNED);
    }

    @Test
    @DisplayName("Older apps that send no device ID keep working")
    void olderAppsKeepTheirGateName() {
        assertThat(service.resolveGate(1L, null, "Main Gate")).isEqualTo("Main Gate");
        assertThat(service.resolveGate(1L, " ", null)).isNull();
    }

    @Test
    @DisplayName("Assigning a gate records who did it and lists the tablet with its gate")
    void assignsGate() {
        GateOfflineDevice device = tablet("a", "Main Gate", false);
        when(deviceRepository.findByCommunityIdAndDeviceId(1L, "a")).thenReturn(Optional.of(device));
        when(deviceRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(deviceRepository.findByCommunityIdOrderByLastSeenAtDesc(1L)).thenReturn(List.of(device));

        assertThat(service.list(1L).get(0).getGateName()).isNull();
        assertThat(service.assignGate(1L, "a", "  North Gate ", 9L).getGateName()).isEqualTo("North Gate");
        assertThat(device.getGateAssignedBy()).isEqualTo(9L);
        assertThat(service.list(1L).get(0).getGateName()).isEqualTo("North Gate");
    }

    @Test
    @DisplayName("A tablet from another community cannot be assigned")
    void rejectsTabletOutsideCommunity() {
        when(deviceRepository.findByCommunityIdAndDeviceId(2L, "a")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.assignGate(2L, "a", "North Gate", 9L)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName("A blocked tablet cannot act online, and unblocking does not bring its old key back")
    void blocksAndUnblocks() {
        GateOfflineDevice device = tablet("a", "North Gate", true);
        when(deviceRepository.findByCommunityIdAndDeviceId(1L, "a")).thenReturn(Optional.of(device));
        when(deviceRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        assertThat(service.setBlocked(1L, "a", true, 9L).getStatus()).isEqualTo("BLOCKED");
        assertThat(device.getStatusChangedBy()).isEqualTo(9L);
        assertThatThrownBy(() -> service.resolveGate(1L, "a", null)).isInstanceOf(GateTabletBlockedException.class);

        assertThat(service.setBlocked(1L, "a", false, 9L).getStatus()).isEqualTo("ACTIVE");
        assertThat(device.getSigningSecret()).isNotEqualTo("s").hasSize(64);
        assertThat(service.resolveGate(1L, "a", null)).isEqualTo("North Gate");
    }

    @Test
    @DisplayName("Blocking a tablet signs out the guard who last used it, only in that society, and only once")
    void blockingSignsOutItsGuard() {
        GateOfflineDevice device = tablet("a", "North Gate", true);
        device.setLastUserId(42L);
        com.manacommunity.api.user.model.AppUser guard = new com.manacommunity.api.user.model.AppUser();
        guard.setId(42L);
        guard.setCommunity(Community.builder().id(1L).build());
        when(deviceRepository.findByCommunityIdAndDeviceId(1L, "a")).thenReturn(Optional.of(device));
        when(deviceRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(users.findById(42L)).thenReturn(Optional.of(guard));

        service.setBlocked(1L, "a", true, 9L);
        assertThat(guard.getTokenInvalidatedBefore()).isNotNull().isBeforeOrEqualTo(LocalDateTime.now());
        org.mockito.Mockito.verify(users).save(guard);

        service.setBlocked(1L, "a", true, 9L); // already blocked: nothing more happens
        org.mockito.Mockito.verify(users, org.mockito.Mockito.times(1)).save(any());

        GateOfflineDevice other = tablet("b", "South Gate", true);
        other.setLastUserId(43L);
        com.manacommunity.api.user.model.AppUser elsewhere = new com.manacommunity.api.user.model.AppUser();
        elsewhere.setId(43L);
        elsewhere.setCommunity(Community.builder().id(2L).build());
        when(deviceRepository.findByCommunityIdAndDeviceId(1L, "b")).thenReturn(Optional.of(other));
        when(users.findById(43L)).thenReturn(Optional.of(elsewhere));
        service.setBlocked(1L, "b", true, 9L);
        assertThat(elsewhere.getTokenInvalidatedBefore()).isNull();
    }

    @Test
    @DisplayName("Approving a waiting tablet makes it work; refusing one blocks it without signing anyone out")
    void approvesOrRefusesWaitingTablets() {
        GateOfflineDevice waiting = tablet("w", "Main Gate", false);
        waiting.setStatus(GateOfflineDevice.PENDING);
        waiting.setLastUserId(42L);
        when(deviceRepository.findByCommunityIdAndDeviceId(1L, "w")).thenReturn(Optional.of(waiting));
        when(deviceRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        assertThatThrownBy(() -> service.resolveGate(1L, "w", "Main Gate")).isInstanceOf(com.manacommunity.api.sync.GateTabletPendingException.class);
        service.setBlocked(1L, "w", false, 9L);
        assertThat(waiting.isActive()).isTrue();

        GateOfflineDevice refused = tablet("r", "Main Gate", false);
        refused.setStatus(GateOfflineDevice.PENDING);
        refused.setLastUserId(43L);
        when(deviceRepository.findByCommunityIdAndDeviceId(1L, "r")).thenReturn(Optional.of(refused));
        service.setBlocked(1L, "r", true, 9L);
        assertThat(refused.getStatus()).isEqualTo(GateOfflineDevice.BLOCKED);
        org.mockito.Mockito.verifyNoInteractions(users);
    }
}
