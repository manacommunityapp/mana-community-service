package com.manacommunity.api.safety;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.gate.ops.GateTestUsers;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.safety.dto.PatrolScanRequest;
import com.manacommunity.api.safety.model.PatrolCheckpoint;
import com.manacommunity.api.safety.repository.GuardShiftRepository;
import com.manacommunity.api.safety.repository.PatrolCheckpointRepository;
import com.manacommunity.api.safety.repository.PatrolLogRepository;
import com.manacommunity.api.safety.service.PatrolCheckpointSetupService;
import com.manacommunity.api.safety.service.impl.PatrolServiceImpl;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PatrolTagScanTest {

    private final PatrolCheckpointRepository checkpoints = mock(PatrolCheckpointRepository.class);
    private final PatrolLogRepository logs = mock(PatrolLogRepository.class);
    private final PatrolServiceImpl service = new PatrolServiceImpl(checkpoints, logs, mock(GuardShiftRepository.class));
    private final AppUser guard = GateTestUsers.user(3, "SECURITY", 5);

    private static Community society(long id) {
        Community c = mock(Community.class);
        when(c.getId()).thenReturn(id);
        return c;
    }

    private PatrolCheckpoint checkpoint(long id, long communityId, boolean active) {
        return PatrolCheckpoint.builder().id(id).community(society(communityId)).name("Tower A lobby").qrCode("PTL-ABC")
                .active(active).build();
    }

    private static PatrolScanRequest tag(String code) {
        PatrolScanRequest r = new PatrolScanRequest();
        r.setTagCode(code);
        return r;
    }

    @Test
    @DisplayName("scanning a tag logs the checkpoint it belongs to in the guard's society")
    void scansByTag() {
        PatrolCheckpoint cp = checkpoint(21, 5, true);
        when(checkpoints.findByCommunityIdAndQrCode(5L, "PTL-ABC")).thenReturn(Optional.of(cp));
        when(logs.save(any())).thenAnswer(call -> call.getArgument(0));
        var response = service.scanCheckpoint(tag(" PTL-ABC "), guard);
        assertThat(response.getCheckpointId()).isEqualTo(21L);
        assertThat(response.getCheckpointName()).isEqualTo("Tower A lobby");
    }

    @Test
    @DisplayName("a tag from elsewhere, an id from another society, a switched-off checkpoint or nothing at all is refused")
    void refusals() {
        assertThatThrownBy(() -> service.scanCheckpoint(tag("PTL-NOPE"), guard)).isInstanceOf(InvalidInputException.class);
        PatrolCheckpoint foreign = checkpoint(30, 99, true);
        PatrolCheckpoint off = checkpoint(22, 5, false);
        when(checkpoints.findById(30L)).thenReturn(Optional.of(foreign));
        PatrolScanRequest byId = new PatrolScanRequest();
        byId.setCheckpointId(30L);
        assertThatThrownBy(() -> service.scanCheckpoint(byId, guard)).isInstanceOf(ResourceNotFoundException.class);
        when(checkpoints.findByCommunityIdAndQrCode(5L, "PTL-OFF")).thenReturn(Optional.of(off));
        assertThatThrownBy(() -> service.scanCheckpoint(tag("PTL-OFF"), guard)).hasMessageContaining("switched off");
        assertThatThrownBy(() -> service.scanCheckpoint(new PatrolScanRequest(), guard)).isInstanceOf(InvalidInputException.class);
    }

    @Test
    @DisplayName("the office creates checkpoints with their own tag codes; guards cannot")
    void setup() {
        CommunityRepository communities = mock(CommunityRepository.class);
        Community own = society(5);
        PatrolCheckpoint existing = checkpoint(1, 5, true);
        when(communities.findById(5L)).thenReturn(Optional.of(own));
        when(checkpoints.save(any())).thenAnswer(call -> call.getArgument(0));
        when(checkpoints.findByCommunityIdOrderBySequenceOrderAsc(5L)).thenReturn(List.of(existing));
        PatrolCheckpointSetupService setup = new PatrolCheckpointSetupService(checkpoints, communities);

        PatrolCheckpoint made = setup.create(GateTestUsers.user(2, "ADMIN", 5), new PatrolCheckpointSetupService.Input("Gate 2", "North", null, null));
        assertThat(made.getQrCode()).startsWith("PTL-").hasSize(14);
        assertThat(made.getActive()).isTrue();
        assertThatThrownBy(() -> setup.create(guard, new PatrolCheckpointSetupService.Input("X", null, null, null)))
                .hasMessageContaining("Only the office");
    }
}
