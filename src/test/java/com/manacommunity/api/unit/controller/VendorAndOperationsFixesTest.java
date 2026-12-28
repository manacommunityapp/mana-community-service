package com.manacommunity.api.unit.controller;

import com.manacommunity.api.food.entity.FoodLoyaltyProgram;
import com.manacommunity.api.food.repository.FoodLoyaltyProgramRepository;
import com.manacommunity.api.food.service.FoodLoyaltyService;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.safety.controller.PatrolController;
import com.manacommunity.api.safety.dto.PatrolLogResponse;
import com.manacommunity.api.safety.model.PatrolCheckpoint;
import com.manacommunity.api.safety.model.PatrolLog;
import com.manacommunity.api.safety.repository.GuardShiftRepository;
import com.manacommunity.api.safety.repository.PatrolCheckpointRepository;
import com.manacommunity.api.safety.repository.PatrolLogRepository;
import com.manacommunity.api.safety.service.PatrolService;
import com.manacommunity.api.safety.service.impl.PatrolServiceImpl;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.lang.reflect.Method;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class VendorAndOperationsFixesTest {

    @Mock
    private FoodLoyaltyProgramRepository foodLoyaltyProgramRepository;

    @InjectMocks
    private FoodLoyaltyService foodLoyaltyService;

    @Test
    void foodLoyaltyListQueriesWithProgramStatusEnumInsteadOfString() throws Exception {
        Method repoMethod = FoodLoyaltyProgramRepository.class.getMethod(
                "findByCommunityIdAndStatus", Long.class, FoodLoyaltyProgram.ProgramStatus.class);
        assertThat(repoMethod).isNotNull();

        FoodLoyaltyProgram program = FoodLoyaltyProgram.builder()
                .id(7L)
                .name("Fresh Rewards")
                .status(FoodLoyaltyProgram.ProgramStatus.ACTIVE)
                .build();
        when(foodLoyaltyProgramRepository.findByCommunityIdAndStatus(1L, FoodLoyaltyProgram.ProgramStatus.ACTIVE))
                .thenReturn(List.of(program));

        List<Map<String, Object>> result = foodLoyaltyService.list(1L);
        assertThat(result).hasSize(1);
        verify(foodLoyaltyProgramRepository).findByCommunityIdAndStatus(1L, FoodLoyaltyProgram.ProgramStatus.ACTIVE);
    }

    @Test
    void patrolLogsSupportsOptionalShiftIdAndFallsBackToCommunityLogs() {
        PatrolService patrolService = mock(PatrolService.class);
        LoggedInUserService users = mock(LoggedInUserService.class);
        UserPrincipal principal = mock(UserPrincipal.class);

        Community community = new Community();
        community.setId(2L);
        AppUser caller = new AppUser();
        caller.setId(4L);
        caller.setCommunity(community);
        when(users.resolve(principal)).thenReturn(caller);

        PatrolLogResponse communityLog = new PatrolLogResponse();
        communityLog.setId(11L);
        when(patrolService.getCommunityPatrolLogs(2L)).thenReturn(List.of(communityLog));

        PatrolLogResponse shiftLog = new PatrolLogResponse();
        shiftLog.setId(22L);
        when(patrolService.getPatrolLogs(99L)).thenReturn(List.of(shiftLog));

        PatrolController controller = new PatrolController(patrolService, users);

        assertThat(controller.getPatrolLogs(null, principal).getBody()).containsExactly(communityLog);
        assertThat(controller.getPatrolLogs(99L, principal).getBody()).containsExactly(shiftLog);
        verify(patrolService).getCommunityPatrolLogs(2L);
        verify(patrolService).getPatrolLogs(99L);
    }

    @Test
    void patrolServiceImplReturnsCommunityLogsOrderedByScannedAtDesc() {
        PatrolCheckpointRepository checkpointRepo = mock(PatrolCheckpointRepository.class);
        PatrolLogRepository logRepo = mock(PatrolLogRepository.class);
        GuardShiftRepository shiftRepo = mock(GuardShiftRepository.class);

        PatrolCheckpoint cp = new PatrolCheckpoint();
        cp.setId(5L);
        cp.setName("North Gate");
        cp.setLocation("Main Gate");

        PatrolLog log = PatrolLog.builder()
                .id(15L)
                .checkpoint(cp)
                .scannedAt(LocalDateTime.now())
                .shiftId(3L)
                .build();
        when(logRepo.findByCommunityIdOrderByScannedAtDesc(2L)).thenReturn(List.of(log));

        PatrolServiceImpl impl = new PatrolServiceImpl(checkpointRepo, logRepo, shiftRepo);
        assertThat(impl.getCommunityPatrolLogs(null)).isEmpty();
        List<PatrolLogResponse> responses = impl.getCommunityPatrolLogs(2L);
        assertThat(responses).hasSize(1);
        assertThat(responses.get(0).getCheckpointName()).isEqualTo("North Gate");
    }
}
