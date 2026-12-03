package com.manacommunity.api.governance.service;

import com.manacommunity.api.governance.controller.ElectionController;
import com.manacommunity.api.governance.controller.GovernanceController;
import com.manacommunity.api.governance.entity.*;
import com.manacommunity.api.governance.repository.*;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.platform.audit.AuditJournalService;
import com.manacommunity.api.polling.engine.AnonymousBallotEngine;
import com.manacommunity.api.polling.engine.PollQuorumEngine;
import com.manacommunity.api.polling.entity.Poll;
import com.manacommunity.api.polling.entity.PollOption;
import com.manacommunity.api.polling.entity.PollSecretReceipt;
import com.manacommunity.api.polling.entity.PollSecretVoterRoll;
import com.manacommunity.api.polling.repository.PollRepository;
import com.manacommunity.api.polling.repository.PollSecretReceiptRepository;
import com.manacommunity.api.polling.repository.PollSecretVoterRollRepository;
import com.manacommunity.api.polling.repository.PollVoteRepository;
import com.manacommunity.api.polling.service.PollService;
import com.manacommunity.api.resident.model.CommunityFlat;
import com.manacommunity.api.resident.model.FlatMembership;
import com.manacommunity.api.resident.repository.CommunityFlatRepository;
import com.manacommunity.api.resident.repository.FlatMembershipRepository;
import com.manacommunity.api.repository.InvoiceRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class GovernanceArchitectureHardeningTest {

    @Mock private CommunityBylawConfigRepository bylawRepo;
    @Mock private CommitteeElectionRepository electionRepo;
    @Mock private CommitteePositionRepository positionRepo;
    @Mock private ElectionNominationRepository nominationRepo;
    @Mock private ElectionVoteRepository electionVoteRepo;
    @Mock private GovernanceMeetingRepository meetingRepo;
    @Mock private GovernanceProposalRepository proposalRepo;
    @Mock private GovernanceBallotRepository ballotRepo;
    @Mock private GovernanceBallotVoteRepository ballotVoteRepo;
    @Mock private GovernanceResolutionRepository resolutionRepo;
    @Mock private GovernanceResolutionVoteRepository resolutionVoteRepo;
    @Mock private GovernanceVaultDocumentRepository vaultRepo;
    @Mock private AgmAttendanceLedgerRepository ledgerRepo;
    @Mock private GovernanceCommitteeApprovalRepository approvalRepo;
    @Mock private GovernanceCommitteeSignoffRepository signoffRepo;
    @Mock private CommunityFlatRepository flatRepo;
    @Mock private FlatMembershipRepository flatMembershipRepo;
    @Mock private InvoiceRepository invoiceRepo;
    @Mock private PollRepository pollRepo;
    @Mock private PollVoteRepository pollVoteRepo;
    @Mock private PollSecretVoterRollRepository secretRollRepo;
    @Mock private PollSecretReceiptRepository secretReceiptRepo;
    @Mock private AuditJournalService auditJournalService;

    @Test
    @DisplayName("CommunityBylawService creates defaults, increments version on update, and records audit log")
    void shouldUpdateBylawsIncrementVersionAndAudit() {
        CommunityBylawConfig initial = CommunityBylawConfig.builder()
                .id(1L).communityId(10L).defaultQuorumPct(new BigDecimal("25.00"))
                .maxProxiesPerHolder(2).version(1).build();
        when(bylawRepo.findByCommunityId(10L)).thenReturn(Optional.of(initial));
        when(bylawRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        CommunityBylawService service = new CommunityBylawService(bylawRepo);
        service.setAuditJournalService(auditJournalService);

        CommunityBylawConfig patch = CommunityBylawConfig.builder()
                .defaultQuorumPct(new BigDecimal("33.33"))
                .maxProxiesPerHolder(1)
                .defaultVotingMode("UDS_WEIGHTED")
                .build();
        CommunityBylawConfig updated = service.updateBylaws(10L, 99L, patch);

        assertThat(updated.getVersion()).isEqualTo(2);
        assertThat(updated.getDefaultQuorumPct()).isEqualByComparingTo("33.33");
        assertThat(updated.getMaxProxiesPerHolder()).isEqualTo(1);
        assertThat(updated.getDefaultVotingMode()).isEqualTo("UDS_WEIGHTED");
        verify(auditJournalService).recordBusiness(eq("BYLAW_UPDATED"), eq("CommunityBylawConfig"), any(), eq(10L), any());
    }

    @Test
    @DisplayName("ElectionLifecycleScheduler transitions NOMINATIONS_OPEN -> VOTING_OPEN -> CLOSED and logs audit")
    void shouldAutoTransitionElectionPhasesOnSchedule() {
        OffsetDateTime now = OffsetDateTime.now();
        CommitteeElection e1 = CommitteeElection.builder()
                .id(5L).communityId(10L).positionId(1L)
                .nominationEnd(now.minusHours(1))
                .votingStart(now.minusHours(1))
                .votingEnd(now.plusDays(2))
                .status("NOMINATIONS_OPEN").build();
        CommitteeElection e2 = CommitteeElection.builder()
                .id(6L).communityId(10L).positionId(2L)
                .nominationEnd(now.minusDays(4))
                .votingStart(now.minusDays(3))
                .votingEnd(now.minusMinutes(5))
                .status("VOTING_OPEN").build();

        when(electionRepo.findByStatusIn(List.of("NOMINATIONS_OPEN", "VOTING_OPEN"))).thenReturn(List.of(e1, e2));
        when(electionRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        ElectionLifecycleScheduler scheduler = new ElectionLifecycleScheduler(electionRepo);
        scheduler.setAuditJournalService(auditJournalService);

        int count = scheduler.advanceScheduledElections(now);
        assertThat(count).isEqualTo(2);
        assertThat(e1.getStatus()).isEqualTo("VOTING_OPEN");
        assertThat(e2.getStatus()).isEqualTo("CLOSED");
        verify(auditJournalService, times(2))
                .recordBusiness(eq("ELECTION_PHASE_TRANSITIONED"), eq("CommitteeElection"), any(), eq(10L), any());
    }

    @Test
    @DisplayName("ElectionController.nominate blocks nominees outside the election community")
    void shouldRejectNomineeOutsideCommunity() {
        CommitteeElection election = CommitteeElection.builder()
                .id(7L).communityId(10L).status("NOMINATIONS_OPEN")
                .nominationEnd(OffsetDateTime.now().plusDays(3)).build();
        when(electionRepo.findById(7L)).thenReturn(Optional.of(election));

        Community otherCommunity = Community.builder().id(99L).name("Other").build();
        CommunityFlat otherFlat = CommunityFlat.builder().id(501L).community(otherCommunity).build();
        when(flatMembershipRepo.findByUserIdWithFlatAndCommunity(88L))
                .thenReturn(List.of(FlatMembership.builder().flat(otherFlat).residentType("OWNER").build()));

        ElectionController controller = new ElectionController(positionRepo, electionRepo, nominationRepo, electionVoteRepo);
        ReflectionTestUtils.setField(controller, "flatMembershipRepo", flatMembershipRepo);

        UserPrincipal staffPrincipal = new UserPrincipal(
                1L,
                "admin@mana.local",
                "",
                List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_ADMIN")),
                null,
                10L
        );
        var resp = controller.nominate(7L, staffPrincipal, Map.of("nomineeId", 88L, "manifesto", "Test"));
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        verify(nominationRepo, never()).save(any());
    }

    @Test
    @DisplayName("AgmQuorumService.registerProxy validates ownership & prevents self-proxy while auditing")
    void shouldValidateFlatOwnershipOnProxyRegistration() {
        GovernanceMeeting meeting = GovernanceMeeting.builder()
                .id(20L).communityId(10L).totalEligibleUnits(100)
                .requiredQuorumPct(new BigDecimal("25.00")).maxProxiesPerHolder(2).build();
        when(meetingRepo.findById(20L)).thenReturn(Optional.of(meeting));
        when(flatMembershipRepo.findByUserIdAndFlatId(50L, 100L)).thenReturn(Optional.empty());

        AgmQuorumService service = new AgmQuorumService(meetingRepo, resolutionRepo, ledgerRepo);
        service.setFlatMembershipRepo(flatMembershipRepo);
        service.setAuditJournalService(auditJournalService);

        assertThatThrownBy(() -> service.registerProxy(20L, 100L, 50L, 50L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("different user");

        assertThatThrownBy(() -> service.registerProxy(20L, 100L, 50L, 51L))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("not a verified owner/member");

        CommunityFlat flat = CommunityFlat.builder().id(100L).build();
        when(flatMembershipRepo.findByUserIdAndFlatId(50L, 100L))
                .thenReturn(Optional.of(FlatMembership.builder().flat(flat).residentType("OWNER").build()));
        when(ledgerRepo.countByMeetingIdAndProxyHolderUserIdAndStatusIn(eq(20L), eq(51L), any())).thenReturn(0L);
        when(ledgerRepo.findByMeetingIdAndFlatId(20L, 100L)).thenReturn(Optional.empty());
        when(ledgerRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        AgmAttendanceLedger saved = service.registerProxy(20L, 100L, 50L, 51L);
        assertThat(saved.getProxyHolderUserId()).isEqualTo(51L);
        verify(auditJournalService).recordBusiness(eq("AGM_PROXY_REGISTERED"), eq("GovernanceMeeting"), eq("20"), eq(10L), any());
    }

    @Test
    @DisplayName("GovernanceController.castVote enforces one-flat-one-vote deduplication")
    void shouldEnforceOneFlatOneVoteOnGovernanceBallot() {
        GovernanceBallot ballot = GovernanceBallot.builder()
                .id(30L).communityId(10L).title("Solar Upgrade").status("ACTIVE")
                .closeAt(LocalDateTime.now().plusDays(2)).votesCast(0).totalEligible(100).build();
        when(ballotRepo.findById(30L)).thenReturn(Optional.of(ballot));
        when(ballotVoteRepo.existsByBallotIdAndFlatId(30L, 100L)).thenReturn(false).thenReturn(true);
        when(ballotVoteRepo.existsByBallotIdAndVoterUserId(30L, 50L)).thenReturn(false);
        when(ballotVoteRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(ballotRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        GovernanceController controller = new GovernanceController(
                meetingRepo, proposalRepo, ballotRepo, resolutionRepo, vaultRepo);
        ReflectionTestUtils.setField(controller, "ballotVoteRepo", ballotVoteRepo);
        ReflectionTestUtils.setField(controller, "auditJournalService", auditJournalService);

        UserPrincipal voter50 = new UserPrincipal(
                50L, "voter50@mana.local", "",
                List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_USER")),
                null, 10L);
        UserPrincipal voter52 = new UserPrincipal(
                52L, "voter52@mana.local", "",
                List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_USER")),
                null, 10L);

        var first = controller.castVote(30L, voter50, Map.of("userId", 50L, "flatId", 100L, "optionId", "YES"));
        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(first.getBody()).containsKey("receiptHash");
        assertThat(ballot.getVotesCast()).isEqualTo(1);

        var duplicateFlat = controller.castVote(30L, voter52, Map.of("userId", 52L, "flatId", 100L, "optionId", "NO"));
        assertThat(duplicateFlat.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    @DisplayName("GovernanceController finalizes special resolution using weighted PollQuorumEngine")
    void shouldFinalizeSpecialResolutionWithWeightedVotes() {
        GovernanceResolution resolution = GovernanceResolution.builder()
                .id(40L).communityId(10L).resolutionNumber("RES-2026-01")
                .title("Amend Terrace Rule").resolutionType("SPECIAL")
                .thresholdPct(new BigDecimal("66.67")).votingStatus("VOTING_OPEN").status("PENDING").build();
        when(resolutionRepo.findById(40L)).thenReturn(Optional.of(resolution));
        when(resolutionVoteRepo.findByResolutionId(40L)).thenReturn(List.of(
                GovernanceResolutionVote.builder().resolutionId(40L).voteChoice("FOR").weightApplied(new BigDecimal("2000")).build(),
                GovernanceResolutionVote.builder().resolutionId(40L).voteChoice("AGAINST").weightApplied(new BigDecimal("500")).build()
        ));
        when(resolutionRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        GovernanceController controller = new GovernanceController(
                meetingRepo, proposalRepo, ballotRepo, resolutionRepo, vaultRepo);
        ReflectionTestUtils.setField(controller, "resolutionVoteRepo", resolutionVoteRepo);
        ReflectionTestUtils.setField(controller, "pollQuorumEngine", new PollQuorumEngine());
        ReflectionTestUtils.setField(controller, "auditJournalService", auditJournalService);

        UserPrincipal staffPrincipal = new UserPrincipal(
                101L, "admin@mana.local", "",
                List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_ADMIN")),
                null, 10L);

        var res = controller.finalizeResolution(40L, staffPrincipal);
        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(res.getBody().get("status")).isEqualTo("PASSED");
        assertThat((Double) res.getBody().get("approvalPercentage")).isEqualTo(80.0);
        verify(auditJournalService).recordBusiness(eq("RESOLUTION_FINALIZED"), eq("GovernanceResolution"), eq("40"), eq(10L), any());
    }

    @Test
    @DisplayName("PollService records decoupled secret poll receipts without userId link")
    void shouldDecoupleAnonymousPollReceiptsFromVoterIdentity() {
        Community comm = Community.builder().id(10L).build();
        AppUser creator = AppUser.builder().id(1L).fullName("Creator").community(comm).build();
        AppUser voter = AppUser.builder().id(50L).fullName("Voter").community(comm).build();
        PollOption optYes = PollOption.builder().id(101L).text("Yes").sortOrder(0).build();
        Poll poll = Poll.builder().id(77L).question("Secret Poll").anonymous(true)
                .votingMode(VotingEligibilityService.MODE_ONE_FLAT_ONE_VOTE)
                .createdBy(creator).community(comm).options(List.of(optYes)).build();

        CommunityFlat flat = CommunityFlat.builder().id(100L).community(comm).udsSqft(BigDecimal.TEN).build();
        when(pollRepo.findById(77L)).thenReturn(Optional.of(poll));
        when(pollVoteRepo.existsByPollIdAndFlatId(77L, 100L)).thenReturn(false);
        when(flatRepo.findById(100L)).thenReturn(Optional.of(flat));
        when(flatMembershipRepo.findByUserIdAndFlatId(50L, 100L))
                .thenReturn(Optional.of(FlatMembership.builder().flat(flat).residentType("OWNER").build()));
        when(invoiceRepo.findByResidentIdOrderByGeneratedAtDesc(50L)).thenReturn(List.of());
        when(secretRollRepo.existsByPollIdAndVoterUserId(77L, 50L)).thenReturn(false).thenReturn(true);
        when(secretRollRepo.existsByPollIdAndFlatId(77L, 100L)).thenReturn(false);
        when(secretRollRepo.countByPollId(77L)).thenReturn(1L);

        List<PollSecretReceipt> savedReceipts = new ArrayList<>();
        when(secretReceiptRepo.save(any())).thenAnswer(inv -> {
            PollSecretReceipt r = inv.getArgument(0);
            savedReceipts.add(r);
            return r;
        });
        when(secretReceiptRepo.findByPollId(77L)).thenReturn(savedReceipts);

        PollService pollService = new PollService(pollRepo, pollVoteRepo);
        pollService.setEligibilityService(new VotingEligibilityService(flatRepo, flatMembershipRepo, invoiceRepo));
        pollService.setSecretBallotCollaborators(new AnonymousBallotEngine(), secretRollRepo, secretReceiptRepo);

        var resp = pollService.voteForFlat(77L, 100L, List.of(101L), voter);
        assertThat(resp.getReceiptCodes()).hasSize(1);
        assertThat(resp.getReceiptCodes().get(0)).startsWith("RCPT-");
        verify(secretRollRepo).save(any(PollSecretVoterRoll.class));
        verify(pollVoteRepo, never()).save(any());

        ArgumentCaptor<PollSecretReceipt> receiptCap = ArgumentCaptor.forClass(PollSecretReceipt.class);
        verify(secretReceiptRepo).save(receiptCap.capture());
        assertThat(receiptCap.getValue().getNullifierHash()).hasSize(64);
    }

    @Test
    @DisplayName("GovernanceCommitteeApprovalService completes multi-member quorum signoff and audits Vault SHA-256")
    void shouldCompleteCommitteeApprovalsAndSealVaultDocument() {
        GovernanceCommitteeApproval req = GovernanceCommitteeApproval.builder()
                .id(90L).communityId(10L).requestType("EXPENSE").title("Lift AMC")
                .requestedBy(1L).requiredApprovals(2).approvalsCount(0).rejectionsCount(0).status("PENDING").build();
        when(approvalRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(approvalRepo.findById(90L)).thenReturn(Optional.of(req));
        when(signoffRepo.existsByApprovalIdAndMemberUserId(eq(90L), any())).thenReturn(false);
        when(signoffRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        GovernanceCommitteeApprovalService approvalService = new GovernanceCommitteeApprovalService(approvalRepo, signoffRepo);
        approvalService.setAuditJournalService(auditJournalService);

        approvalService.signoff(90L, 101L, "APPROVE", "Looks good");
        assertThat(req.getStatus()).isEqualTo("PENDING");
        assertThat(req.getApprovalsCount()).isEqualTo(1);

        approvalService.signoff(90L, 102L, "APPROVE", "Approved");
        assertThat(req.getStatus()).isEqualTo("APPROVED");
        assertThat(req.getApprovalsCount()).isEqualTo(2);

        GovernanceVaultDocument doc = GovernanceVaultDocument.builder()
                .id(12L).communityId(10L).title("Signed Minutes").category("MINUTES")
                .documentUrl("https://vault.mana/agm-2026.pdf").build();
        when(vaultRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(vaultRepo.findById(12L)).thenReturn(Optional.of(doc));

        GovernanceController controller = new GovernanceController(
                meetingRepo, proposalRepo, ballotRepo, resolutionRepo, vaultRepo);
        ReflectionTestUtils.setField(controller, "auditJournalService", auditJournalService);

        UserPrincipal staffPrincipal = new UserPrincipal(
                101L,
                "admin@mana.local",
                "",
                List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_ADMIN")),
                null,
                10L
        );

        var uploaded = controller.uploadVaultDoc(staffPrincipal, doc);
        assertThat(uploaded.getBody().getSha256Hash()).hasSize(64);
        assertThat(uploaded.getBody().isDigitalSealVerified()).isTrue();

        var verifyResp = controller.verifyVaultDocument(12L, staffPrincipal);
        assertThat(verifyResp.getBody().get("digitalSealVerified")).isEqualTo(true);
    }
}
