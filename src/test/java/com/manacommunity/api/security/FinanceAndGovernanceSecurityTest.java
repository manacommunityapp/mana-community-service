package com.manacommunity.api.security;

import com.manacommunity.api.finance.controller.MaintenanceDuesController;
import com.manacommunity.api.finance.repository.GeneralLedgerEntryRepository;
import com.manacommunity.api.finance.wallet.service.CommunityWalletService;
import com.manacommunity.api.governance.controller.CommunityBylawController;
import com.manacommunity.api.governance.controller.ElectionController;
import com.manacommunity.api.governance.controller.GovernanceController;
import com.manacommunity.api.governance.controller.NocController;
import com.manacommunity.api.governance.entity.CommitteeElection;
import com.manacommunity.api.governance.entity.CommunityBylawConfig;
import com.manacommunity.api.governance.entity.GovernanceBallot;
import com.manacommunity.api.governance.entity.GovernanceProposal;
import com.manacommunity.api.governance.entity.GovernanceProposalSupport;
import com.manacommunity.api.governance.entity.GovernanceResolution;
import com.manacommunity.api.governance.entity.NocRequest;
import com.manacommunity.api.governance.repository.CommitteeElectionRepository;
import com.manacommunity.api.governance.repository.CommitteePositionRepository;
import com.manacommunity.api.governance.repository.ElectionNominationRepository;
import com.manacommunity.api.governance.repository.ElectionVoteRepository;
import com.manacommunity.api.governance.repository.GovernanceBallotRepository;
import com.manacommunity.api.governance.repository.GovernanceMeetingRepository;
import com.manacommunity.api.governance.repository.GovernanceProposalRepository;
import com.manacommunity.api.governance.repository.GovernanceProposalSupportRepository;
import com.manacommunity.api.governance.repository.GovernanceResolutionRepository;
import com.manacommunity.api.governance.repository.GovernanceVaultDocumentRepository;
import com.manacommunity.api.governance.repository.NocRequestRepository;
import com.manacommunity.api.governance.service.CommunityBylawService;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.model.Invoice;
import com.manacommunity.api.payments.config.RazorpayProperties;
import com.manacommunity.api.payments.exception.PaymentVerificationException;
import com.manacommunity.api.repository.InvoiceRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FinanceAndGovernanceSecurityTest {

    @Mock private InvoiceRepository invoiceRepository;
    @Mock private AppUserRepository appUserRepository;
    @Mock private GeneralLedgerEntryRepository glRepository;
    @Mock private CommunityWalletService walletService;
    @Mock private RazorpayProperties razorpayProperties;

    @Mock private GovernanceMeetingRepository meetingRepo;
    @Mock private GovernanceProposalRepository proposalRepo;
    @Mock private GovernanceProposalSupportRepository proposalSupportRepo;
    @Mock private GovernanceBallotRepository ballotRepo;
    @Mock private GovernanceResolutionRepository resolutionRepo;
    @Mock private GovernanceVaultDocumentRepository vaultRepo;

    @Mock private CommitteePositionRepository positionRepo;
    @Mock private CommitteeElectionRepository electionRepo;
    @Mock private ElectionNominationRepository nominationRepo;
    @Mock private ElectionVoteRepository electionVoteRepo;
    @Mock private NocRequestRepository nocRepo;
    @Mock private CommunityBylawService bylawService;

    private MaintenanceDuesController duesController;
    private GovernanceController governanceController;
    private ElectionController electionController;
    private NocController nocController;
    private CommunityBylawController bylawController;

    private UserPrincipal residentComm10;
    private UserPrincipal staffComm10;
    private UserPrincipal residentComm20;

    @BeforeEach
    void setUp() {
        duesController = new MaintenanceDuesController(
                invoiceRepository, appUserRepository, glRepository, walletService, razorpayProperties,
                new com.manacommunity.api.finance.service.InvoiceSettlementService(invoiceRepository,
                        org.mockito.Mockito.mock(com.manacommunity.api.payments.repository.PaymentOrderRepository.class)));

        governanceController = new GovernanceController(
                meetingRepo, proposalRepo, ballotRepo, resolutionRepo, vaultRepo);
        ReflectionTestUtils.setField(governanceController, "proposalSupportRepo", proposalSupportRepo);

        electionController = new ElectionController(
                positionRepo, electionRepo, nominationRepo, electionVoteRepo);
        nocController = new NocController(nocRepo);
        bylawController = new CommunityBylawController(bylawService);

        residentComm10 = new UserPrincipal(
                101L, "res101@mana.local", "",
                List.of(new SimpleGrantedAuthority("ROLE_USER")), null, 10L);
        staffComm10 = new UserPrincipal(
                102L, "admin102@mana.local", "",
                List.of(new SimpleGrantedAuthority("ROLE_ADMIN")), null, 10L);
        residentComm20 = new UserPrincipal(
                201L, "res201@mana.local", "",
                List.of(new SimpleGrantedAuthority("ROLE_USER")), null, 20L);
    }

    private Invoice buildInvoice(Long id, Long communityId, Long residentId, String status) {
        Community c = Community.builder().id(communityId).name("Comm " + communityId).build();
        AppUser u = AppUser.builder().id(residentId).flatNo("A-101").fullName("Resident " + residentId).build();
        return Invoice.builder()
                .id(id)
                .invoiceNumber("INV-" + id)
                .community(c)
                .resident(u)
                .totalAmount(new BigDecimal("4500.00"))
                .dueDate(LocalDate.now().plusDays(10))
                .status(status)
                .build();
    }

    @Test
    @DisplayName("MaintenanceDuesController enforces ownership, community isolation, and verified payment rules")
    void maintenanceDuesControllerEnforcesAuthorizationAndPaymentVerification() {
        Invoice otherResidentInv = buildInvoice(55L, 10L, 999L, "PENDING");
        when(invoiceRepository.findById(55L)).thenReturn(Optional.of(otherResidentInv));

        assertThatThrownBy(() -> duesController.getDueById(55L, residentComm10))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> duesController.getDueById(55L, residentComm20))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> duesController.getSummary(20L, residentComm10))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> duesController.getDues(20L, 0, 20, null, staffComm10))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> duesController.generateBulkDues(Map.of(), residentComm10))
                .isInstanceOf(AccessDeniedException.class);

        Invoice ownInv = buildInvoice(77L, 10L, 101L, "PENDING");
        when(invoiceRepository.findById(77L)).thenReturn(Optional.of(ownInv));

        assertThatThrownBy(() -> duesController.payDue(77L, Map.of("paymentMode", "UPI"), residentComm10))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessageContaining("verified gateway signature or wallet debit");

        assertThatThrownBy(() -> duesController.payDue(
                77L, Map.of("orderId", "order_mana_999_wrong", "paymentId", "pay_1", "signature", "sig"), residentComm10))
                .isInstanceOf(PaymentVerificationException.class);

        var walletResp = duesController.payDue(77L, Map.of("paymentMode", "WALLET"), residentComm10);
        assertThat(walletResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        verify(walletService).payInvoice(101L, 10L, 77L, new BigDecimal("4500.00"));
        assertThat(ownInv.getStatus()).isEqualTo("PAID");

        assertThatThrownBy(() -> duesController.payDue(77L, Map.of("paymentMode", "WALLET"), staffComm10))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("already been settled");
    }

    @Test
    @DisplayName("GovernanceController prevents repeat proposal support, forged actor IDs, and unauthorized resolution writes")
    void governanceControllerEnforcesActorAndRoleChecks() {
        GovernanceProposal proposal = GovernanceProposal.builder()
                .id(12L).communityId(10L).title("Solar Microgrid").supportCount(3).status("OPEN").build();
        when(proposalRepo.findById(12L)).thenReturn(Optional.of(proposal));
        when(proposalSupportRepo.existsByProposalIdAndUserId(12L, 101L)).thenReturn(false).thenReturn(true);

        var firstSupport = governanceController.supportProposal(12L, residentComm10);
        assertThat(firstSupport.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(firstSupport.getBody().get("supportCount")).isEqualTo(4);
        verify(proposalSupportRepo).save(any(GovernanceProposalSupport.class));

        var duplicateSupport = governanceController.supportProposal(12L, residentComm10);
        assertThat(duplicateSupport.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

        assertThatThrownBy(() -> governanceController.supportProposal(12L, residentComm20))
                .isInstanceOf(AccessDeniedException.class);

        GovernanceBallot ballot = GovernanceBallot.builder().id(8L).communityId(10L).status("ACTIVE").build();
        when(ballotRepo.findById(8L)).thenReturn(Optional.of(ballot));
        assertThatThrownBy(() -> governanceController.castVote(8L, residentComm10, Map.of("userId", 999L, "flatId", 1L)))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessageContaining("behalf of another user");

        assertThatThrownBy(() -> governanceController.createResolution(residentComm10, GovernanceResolution.builder().title("X").build()))
                .isInstanceOf(AccessDeniedException.class);

        GovernanceResolution openRes = GovernanceResolution.builder()
                .id(9L).communityId(10L).votingStatus("VOTING_OPEN").build();
        when(resolutionRepo.findById(9L)).thenReturn(Optional.of(openRes));
        assertThatThrownBy(() -> governanceController.voteOnResolution(9L, residentComm10, Map.of("userId", 888L, "flatId", 1L)))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessageContaining("behalf of another user");
    }

    @Test
    @DisplayName("ElectionController, NocController, and CommunityBylawController reject impersonation and cross-tenant writes")
    void electionNocAndBylawEnforceSecurityBoundaries() {
        CommitteeElection election = CommitteeElection.builder()
                .id(31L).communityId(10L).status("VOTING_OPEN").build();
        when(electionRepo.findById(31L)).thenReturn(Optional.of(election));

        assertThatThrownBy(() -> electionController.vote(31L, residentComm10, Map.of("voterId", 999L, "nominationId", 5L)))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessageContaining("behalf of another user");
        assertThatThrownBy(() -> electionController.vote(31L, residentComm20, Map.of("nominationId", 5L)))
                .isInstanceOf(AccessDeniedException.class);

        assertThatThrownBy(() -> nocController.getMyRequests(residentComm10, 999L))
                .isInstanceOf(AccessDeniedException.class);

        when(nocRepo.save(any(NocRequest.class))).thenAnswer(inv -> inv.getArgument(0));
        NocRequest forgedReq = new NocRequest();
        forgedReq.setResidentId(999L);
        var submittedNoc = nocController.submitRequest(residentComm10, forgedReq);
        assertThat(submittedNoc.getBody().data().getResidentId()).isEqualTo(101L);
        assertThat(submittedNoc.getBody().data().getCommunityId()).isEqualTo(10L);

        assertThatThrownBy(() -> bylawController.updateBylaws(residentComm10, 10L, new CommunityBylawConfig()))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> bylawController.updateBylaws(staffComm10, 20L, new CommunityBylawConfig()))
                .isInstanceOf(AccessDeniedException.class);
    }
}
