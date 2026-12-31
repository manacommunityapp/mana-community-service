package com.manacommunity.api.cfbos.unit.approval;

import com.manacommunity.api.cfbos.approval.dto.ApprovalActionRequest;
import com.manacommunity.api.cfbos.approval.dto.ApprovalResponse;
import com.manacommunity.api.cfbos.approval.dto.SubmitApprovalRequest;
import com.manacommunity.api.cfbos.approval.entity.ApprovalRequest;
import com.manacommunity.api.cfbos.approval.entity.ApprovalStep;
import com.manacommunity.api.cfbos.approval.entity.CfbosApprovalWorkflow;
import com.manacommunity.api.cfbos.approval.event.ApprovalDecided;
import com.manacommunity.api.cfbos.approval.repository.ApprovalActionRepository;
import com.manacommunity.api.cfbos.approval.repository.ApprovalRequestRepository;
import com.manacommunity.api.cfbos.approval.repository.CfbosApprovalWorkflowRepository;
import com.manacommunity.api.cfbos.approval.service.ApprovalWorkflowService;
import com.manacommunity.api.cfbos.shared.enums.ApprovalState;
import com.manacommunity.api.cfbos.shared.exception.CfbosException;
import com.manacommunity.api.cfbos.shared.exception.CfbosResourceNotFoundException;
import com.manacommunity.api.support.TestDataBuilder;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ApprovalWorkflowServiceTest {

    private static final long MAKER = 10L;

    @Mock private CfbosApprovalWorkflowRepository workflowRepository;
    @Mock private ApprovalRequestRepository requestRepository;
    @Mock private ApprovalActionRepository actionRepository;
    @Mock private ApplicationEventPublisher events;
    @Mock private AppUserRepository users;

    private ApprovalWorkflowService service;

    @BeforeEach
    void setUp() {
        service = new ApprovalWorkflowService(workflowRepository, requestRepository, actionRepository, events, users);
        lenient().when(requestRepository.save(any(ApprovalRequest.class))).thenAnswer(i -> i.getArgument(0));
    }

    private static CfbosApprovalWorkflow workflow(String... roles) {
        List<ApprovalStep> steps = new ArrayList<>();
        for (String role : roles) {
            steps.add(ApprovalStep.builder().stepOrder(steps.size() + 1).approverRole(role).isAutoApprove(false).build());
        }
        return CfbosApprovalWorkflow.builder().id(1L).name("Expense").steps(steps).build();
    }

    private ApprovalRequest pending(String... roles) {
        ApprovalRequest request = ApprovalRequest.builder().id(7L).workflow(workflow(roles)).entityType("EXPENSE")
                .entityId(100L).submittedBy(MAKER).communityId(1L).build();
        lenient().when(requestRepository.findForDecision(7L)).thenReturn(Optional.of(request));
        lenient().when(requestRepository.findById(7L)).thenReturn(Optional.of(request));
        return request;
    }

    private static AppUser person(long id, String role) {
        return TestDataBuilder.appUser(id, "p" + id + "@test.com", role);
    }

    private static ApprovalActionRequest decide(ApprovalState action, String comments) {
        return ApprovalActionRequest.builder().requestId(7L).action(action).comments(comments).build();
    }

    private static SubmitApprovalRequest submission() {
        return SubmitApprovalRequest.builder().entityType("EXPENSE").entityId(100L).amount(new BigDecimal("5000.00"))
                .submittedBy(MAKER).communityId(1L).build();
    }

    @Test
    void nothingIsApprovedJustBecauseNoWorkflowExists() {
        assertThatThrownBy(() -> service.submitRequest(submission())).isInstanceOf(CfbosException.class);
        verify(requestRepository, never()).save(any());
    }

    @Test
    void aSubmittedRequestWaitsForItsFirstStepInItsSociety() {
        when(workflowRepository.findFirstByEntityTypeAndCommunityIdIsNullAndIsActiveTrueOrderByIdDesc("EXPENSE"))
                .thenReturn(Optional.of(workflow("TREASURER")));

        ApprovalResponse response = service.submitRequest(submission());

        assertThat(response.getStatus()).isEqualTo(ApprovalState.PENDING);
        assertThat(response.getApproverRole()).isEqualTo("TREASURER");
        assertThat(response.getCommunityId()).isEqualTo(1L);
        assertThat(response.getSubmittedBy()).isEqualTo(MAKER);
    }

    @Test
    void aRequestWithoutAKnownMakerIsRefused() {
        SubmitApprovalRequest anonymous = submission();
        anonymous.setSubmittedBy(null);

        assertThatThrownBy(() -> service.submitRequest(anonymous)).isInstanceOf(CfbosException.class);
    }

    @Test
    void theWaitingListNamesWhoAskedAndOffersTheDecisionOnlyToWhoCanMakeIt() {
        AppUser maker = person(MAKER, "TREASURER");
        maker.setFullName("Asha Rao");
        ApprovalRequest request = pending("TREASURER", "SECRETARY");
        when(requestRepository.findByStatusAndCommunityId(ApprovalState.PENDING, 1L)).thenReturn(List.of(request));
        when(users.findAllById(List.of(MAKER))).thenReturn(List.of(maker));

        ApprovalResponse forTreasurer = service.getPendingRequests(person(20L, "TREASURER")).get(0);
        assertThat(forTreasurer.getSubmittedByName()).isEqualTo("Asha Rao");
        assertThat(forTreasurer.getTotalSteps()).isEqualTo(2);
        assertThat(forTreasurer.getMayDecide()).isTrue();

        assertThat(service.getPendingRequests(maker).get(0).getMayDecide()).isFalse();
        assertThat(service.getPendingRequests(person(21L, "SECRETARY")).get(0).getMayDecide()).isFalse();
        assertThat(service.getPendingRequests(person(22L, "MEMBER"))).isEmpty();
    }

    @Test
    void theMakerCannotApproveEvenWithTheRightRole() {
        ApprovalRequest request = pending("TREASURER");

        assertThatThrownBy(() -> service.processAction(decide(ApprovalState.APPROVED, null), person(MAKER, "TREASURER")))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> service.processAction(decide(ApprovalState.APPROVED, null), person(MAKER, "SUPER_ADMIN")))
                .isInstanceOf(AccessDeniedException.class);
        assertThat(request.getStatus()).isEqualTo(ApprovalState.PENDING);
        verify(actionRepository, never()).save(any());
    }

    @Test
    void anAdminWithoutTheStepsRoleCannotApprove() {
        pending("TREASURER");

        assertThatThrownBy(() -> service.processAction(decide(ApprovalState.APPROVED, null), person(20L, "COMMUNITY_ADMIN")))
                .isInstanceOf(AccessDeniedException.class).hasMessageContaining("TREASURER");
    }

    @Test
    void anApproverFromAnotherSocietyDoesNotFindTheRequest() {
        pending("TREASURER").setCommunityId(2L);

        assertThatThrownBy(() -> service.processAction(decide(ApprovalState.APPROVED, null), person(20L, "TREASURER")))
                .isInstanceOf(CfbosResourceNotFoundException.class);
        assertThatThrownBy(() -> service.getRequestById(7L, person(20L, "COMMUNITY_ADMIN")))
                .isInstanceOf(CfbosResourceNotFoundException.class);
    }

    @Test
    void theLastStepDecidesAndEachStepNeedsAnotherPerson() {
        pending("TREASURER", "PRESIDENT");
        AppUser both = person(20L, "TREASURER, PRESIDENT");

        ApprovalResponse first = service.processAction(decide(ApprovalState.APPROVED, null), both);
        assertThat(first.getStatus()).isEqualTo(ApprovalState.PENDING);
        assertThat(first.getApproverRole()).isEqualTo("PRESIDENT");
        verify(events, never()).publishEvent(any(Object.class));

        assertThatThrownBy(() -> service.processAction(decide(ApprovalState.APPROVED, null), both))
                .isInstanceOf(AccessDeniedException.class);

        ApprovalResponse last = service.processAction(decide(ApprovalState.APPROVED, null), person(21L, "PRESIDENT"));
        assertThat(last.getStatus()).isEqualTo(ApprovalState.APPROVED);
        assertThat(last.getActions()).extracting(ApprovalResponse.ActionRecord::getActorId).containsExactly(20L, 21L);
        verify(events).publishEvent(new ApprovalDecided(7L, "EXPENSE", 100L, ApprovalState.APPROVED));
    }

    @Test
    void aRejectionNeedsAReasonAndEndsTheRequest() {
        pending("TREASURER", "PRESIDENT");
        AppUser treasurer = person(20L, "TREASURER");

        assertThatThrownBy(() -> service.processAction(decide(ApprovalState.REJECTED, " "), treasurer))
                .isInstanceOf(CfbosException.class);

        assertThat(service.processAction(decide(ApprovalState.REJECTED, "No bill attached"), treasurer).getStatus())
                .isEqualTo(ApprovalState.REJECTED);
        verify(events).publishEvent(new ApprovalDecided(7L, "EXPENSE", 100L, ApprovalState.REJECTED));
        assertThatThrownBy(() -> service.processAction(decide(ApprovalState.APPROVED, null), person(21L, "TREASURER")))
                .isInstanceOf(CfbosException.class);
    }

    @Test
    void residentsSeeOnlyRequestsThatConcernThem() {
        ApprovalRequest request = pending("TREASURER");
        when(requestRepository.findByStatusAndCommunityId(ApprovalState.PENDING, 1L)).thenReturn(List.of(request));

        assertThat(service.getPendingRequests(person(30L, "MEMBER"))).isEmpty();
        assertThat(service.getPendingRequests(person(MAKER, "MEMBER"))).hasSize(1);
        assertThat(service.getPendingRequests(person(20L, "TREASURER"))).hasSize(1);
        assertThat(service.getPendingRequests(person(21L, "COMMUNITY_ADMIN"))).hasSize(1);
    }
}
