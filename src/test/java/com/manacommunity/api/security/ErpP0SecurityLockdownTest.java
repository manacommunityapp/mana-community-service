package com.manacommunity.api.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.access.entity.TemporaryAccessToken;
import com.manacommunity.api.access.repository.TemporaryAccessTokenRepository;
import com.manacommunity.api.access.service.TemporaryAccessTokenService;
import com.manacommunity.api.community.DirectoryController;
import com.manacommunity.api.concurrencydrill.controller.ConcurrencyDrillController;
import com.manacommunity.api.concurrencydrill.service.AtomicGateApprovalService;
import com.manacommunity.api.concurrencydrill.service.AtomicGateApprovalService.ApprovalDecisionResult;
import com.manacommunity.api.concurrencydrill.service.KeysetErpExportService;
import com.manacommunity.api.constants.PermissionConstants;
import com.manacommunity.api.controller.InventoryLotScrapController;
import com.manacommunity.api.controller.InventoryPickingController;
import com.manacommunity.api.controller.InventoryProductController;
import com.manacommunity.api.controller.InventoryWarehouseController;
import com.manacommunity.api.controller.MaintenanceController;
import com.manacommunity.api.document.dto.DocumentAccessGrantRequest;
import com.manacommunity.api.document.entity.Document;
import com.manacommunity.api.document.entity.DocumentAccessGrant;
import com.manacommunity.api.document.repository.DocumentAccessGrantRepository;
import com.manacommunity.api.document.repository.DocumentDownloadLogRepository;
import com.manacommunity.api.document.repository.DocumentRepository;
import com.manacommunity.api.document.repository.DocumentVersionRepository;
import com.manacommunity.api.document.service.DocumentAccessService;
import com.manacommunity.api.document.service.DocumentS3Service;
import com.manacommunity.api.document.service.DocumentScanService;
import com.manacommunity.api.document.service.DocumentService;
import com.manacommunity.api.finance.compliance.controller.ComplianceController;
import com.manacommunity.api.finance.compliance.dto.GenerateReportRequest;
import com.manacommunity.api.finance.compliance.entity.GeneratedReport;
import com.manacommunity.api.finance.compliance.repository.ComplianceReportConfigRepository;
import com.manacommunity.api.finance.compliance.repository.GeneratedReportRepository;
import com.manacommunity.api.finance.compliance.service.ComplianceReportService;
import com.manacommunity.api.finance.dto.FinanceCreditNoteDto;
import com.manacommunity.api.finance.entity.FinanceCreditNote;
import com.manacommunity.api.finance.repository.FinanceCreditNoteRepository;
import com.manacommunity.api.finance.service.FinanceCreditNoteService;
import com.manacommunity.api.forensics.controller.ForensicsController;
import com.manacommunity.api.hrm.controller.HrLeaveController;
import com.manacommunity.api.hrm.controller.HrRbacController;
import com.manacommunity.api.hrm.enums.HrmRole;
import com.manacommunity.api.hrm.service.HrEmployeeService;
import com.manacommunity.api.hrm.service.HrLeaveService;
import com.manacommunity.api.hrm.service.HrOrganizationService;
import com.manacommunity.api.hrm.service.HrRbacService;
import com.manacommunity.api.iot.metering.SmartMeterController;
import com.manacommunity.api.media.config.MediaProperties;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.model.LedgerAccount;
import com.manacommunity.api.model.LedgerEntry;
import com.manacommunity.api.noticeboard.statutory.controller.StatutoryNoticeController;
import com.manacommunity.api.payments.controller.PaymentReconciliationController;
import com.manacommunity.api.procurement.controller.VendorProcurementController;
import com.manacommunity.api.rbac.service.ErpTenantGuard;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.repository.LedgerAccountRepository;
import com.manacommunity.api.repository.LedgerEntryRepository;
import com.manacommunity.api.safety.controller.GuardStatsController;
import com.manacommunity.api.safety.repository.SecurityIncidentRepository;
import com.manacommunity.api.service.LedgerService;
import com.manacommunity.api.service.LedgerService.JournalLine;
import com.manacommunity.api.staffpayroll.controller.StaffPayrollController;
import com.manacommunity.api.tenancy.controller.TenancyWorkflowController;
import com.manacommunity.api.tenancy.entity.TenantRecord;
import com.manacommunity.api.tenancy.repository.MoveSlotRepository;
import com.manacommunity.api.tenancy.repository.TenantRecordRepository;
import com.manacommunity.api.tenancy.service.DocumentVerificationService;
import com.manacommunity.api.tenancy.service.MoveOutSagaService;
import com.manacommunity.api.tenancy.service.MoveSlotThrottlingService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import com.manacommunity.api.visitor.entity.VisitorPass;
import com.manacommunity.api.visitor.repository.VisitorPassRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ErpP0SecurityLockdownTest {

    private UserPrincipal principal(long userId, long communityId, String... roles) {
        List<SimpleGrantedAuthority> auths = java.util.Arrays.stream(roles)
                .map(r -> new SimpleGrantedAuthority("ROLE_" + r))
                .toList();
        return new UserPrincipal(userId, "u" + userId + "@mana.test", "", auths, null, communityId);
    }

    private Community community(long id) {
        Community c = new Community();
        c.setId(id);
        c.setName("Society " + id);
        return c;
    }

    private AppUser appUser(long id, Community c, String phone) {
        AppUser u = new AppUser();
        u.setId(id);
        u.setFullName("User " + id);
        u.setFlatNo("A-10" + id);
        u.setBlock("A");
        u.setPhone(phone);
        u.setCommunity(c);
        return u;
    }

    @Test
    void permissionConstants_seedAllSocietyCommitteeRoles() {
        List<String> expectedRoles = List.of(
                PermissionConstants.ROLE_TREASURER,
                PermissionConstants.ROLE_SECRETARY,
                PermissionConstants.ROLE_PRESIDENT,
                PermissionConstants.ROLE_ESTATE_MANAGER,
                PermissionConstants.ROLE_FACILITY_ADMIN,
                PermissionConstants.ROLE_FACILITY_MANAGER,
                PermissionConstants.ROLE_ACCOUNTANT
        );
        for (String role : expectedRoles) {
            List<String> perms = PermissionConstants.ROLE_TO_PERMISSIONS.get(role);
            assertNotNull(perms, "Missing permissions mapping for role " + role);
            assertFalse(perms.isEmpty(), "Empty permissions list for role " + role);
        }
        assertTrue(PermissionConstants.ROLE_TO_PERMISSIONS.get(PermissionConstants.ROLE_TREASURER)
                .contains(PermissionConstants.VIEW_ADMIN));
    }

    @Test
    void erpControllers_carryClassLevelPreAuthorizeGuards() {
        List<Class<?>> guardedControllers = List.of(
                MaintenanceController.class,
                InventoryProductController.class,
                InventoryWarehouseController.class,
                InventoryLotScrapController.class,
                InventoryPickingController.class,
                com.manacommunity.api.controller.AssetAuditController.class,
                com.manacommunity.api.assetaudit.controller.AssetAuditController.class,
                VendorProcurementController.class,
                SmartMeterController.class,
                PaymentReconciliationController.class,
                ComplianceController.class,
                ForensicsController.class,
                StatutoryNoticeController.class,
                TenancyWorkflowController.class,
                StaffPayrollController.class,
                GuardStatsController.class
        );
        for (Class<?> ctrl : guardedControllers) {
            assertNotNull(ctrl.getAnnotation(PreAuthorize.class),
                    ctrl.getSimpleName() + " must declare @PreAuthorize at class level");
        }
    }

    @Test
    void erpTenantGuard_enforcesStaffRolesAndBlocksCrossCommunityAccess() {
        UserPrincipal resident = principal(10L, 1L, "USER");
        UserPrincipal treasurer = principal(11L, 1L, "TREASURER");
        UserPrincipal superAdmin = principal(1L, 1L, "SUPER_ADMIN");

        assertFalse(ErpTenantGuard.isCommunityStaff(resident));
        assertTrue(ErpTenantGuard.isCommunityStaff(treasurer));
        assertThrows(AccessDeniedException.class, () -> ErpTenantGuard.requireStaff(resident));

        assertEquals(1L, ErpTenantGuard.resolveScopedCommunityId(treasurer, null));
        assertEquals(1L, ErpTenantGuard.resolveScopedCommunityId(treasurer, 1L));
        assertThrows(AccessDeniedException.class, () -> ErpTenantGuard.resolveScopedCommunityId(treasurer, 2L));
        assertEquals(2L, ErpTenantGuard.resolveScopedCommunityId(superAdmin, 2L));

        assertThrows(AccessDeniedException.class, () -> ErpTenantGuard.requireSameCommunity(treasurer, 2L));
        assertThrows(AccessDeniedException.class, () -> ErpTenantGuard.requireSameCommunity(treasurer, null));
        assertDoesNotThrow(() -> ErpTenantGuard.requireSameCommunity(superAdmin, 2L));
    }

    @Test
    void complianceControllerAndReportService_enforceCommunityFilterAndTenantOwnership() {
        ComplianceReportService reportService = mock(ComplianceReportService.class);
        GeneratedReportRepository reportRepo = mock(GeneratedReportRepository.class);
        ComplianceReportConfigRepository configRepo = mock(ComplianceReportConfigRepository.class);
        LoggedInUserService loggedIn = mock(LoggedInUserService.class);

        ComplianceController ctrl = new ComplianceController(reportService, reportRepo, configRepo, loggedIn);
        UserPrincipal adminSoc1 = principal(10L, 1L, "TREASURER");

        GeneratedReport soc2Report = GeneratedReport.builder().id(99L).communityId(2L).reportType("GST_SUMMARY").build();
        when(reportRepo.findById(99L)).thenReturn(Optional.of(soc2Report));
        assertThrows(AccessDeniedException.class, () -> ctrl.getReport(adminSoc1, 99L));

        GenerateReportRequest crossTenantReq = new GenerateReportRequest();
        crossTenantReq.setCommunityId(2L);
        crossTenantReq.setReportType("GST_SUMMARY");
        crossTenantReq.setPeriod("2026-10");
        assertThrows(AccessDeniedException.class, () -> ctrl.generateReport(adminSoc1, crossTenantReq));

        // Verify native SQL queries bind :cid for GST_SUMMARY & TDS_SUMMARY
        EntityManager em = mock(EntityManager.class);
        Query q = mock(Query.class);
        when(em.createNativeQuery(anyString())).thenReturn(q);
        when(q.setParameter(anyString(), any())).thenReturn(q);
        when(q.getResultList()).thenReturn(List.of());

        ComplianceReportService realReportService = new ComplianceReportService(configRepo, reportRepo, em, new ObjectMapper());
        realReportService.generateGstSummary(42L, "2026-10");
        verify(q).setParameter("cid", 42L);
        realReportService.generateTdsSummary(42L, "2026-Q3");
        verify(q, times(2)).setParameter("cid", 42L);
    }

    @Test
    void ledgerService_blocksCrossCommunityAccountPostingAndReversal() {
        LedgerAccountRepository accountRepo = mock(LedgerAccountRepository.class);
        LedgerEntryRepository entryRepo = mock(LedgerEntryRepository.class);
        CommunityRepository communityRepo = mock(CommunityRepository.class);
        LedgerService ledger = new LedgerService(accountRepo, entryRepo, communityRepo);

        Community soc1 = community(1L);
        Community soc2 = community(2L);
        when(communityRepo.findById(1L)).thenReturn(Optional.of(soc1));

        LedgerAccount soc2Account = LedgerAccount.builder().id(55L).community(soc2).accountCode("1000").accountType("ASSET").build();
        when(accountRepo.findById(55L)).thenReturn(Optional.of(soc2Account));

        List<JournalLine> balanced = List.of(
                new JournalLine(55L, "DEBIT", BigDecimal.TEN),
                new JournalLine(55L, "CREDIT", BigDecimal.TEN)
        );
        assertThrows(AccessDeniedException.class,
                () -> ledger.postJournalEntry(1L, balanced, "cross-tenant test", "REF", 1L, 10L));

        LedgerEntry soc2Entry = LedgerEntry.builder().journalId("J-9").community(soc2).account(soc2Account)
                .entryType("DEBIT").amount(BigDecimal.TEN).build();
        when(entryRepo.findByJournalId("J-9")).thenReturn(List.of(soc2Entry));
        assertThrows(AccessDeniedException.class,
                () -> ledger.reverseJournalEntry("J-9", 10L, 1L));
    }

    @Test
    void vyaparCreditNoteService_failsClosedWithoutTenantAndIsolatesCommunities() {
        FinanceCreditNoteRepository repo = mock(FinanceCreditNoteRepository.class);
        FinanceCreditNoteService service = new FinanceCreditNoteService(repo);

        // No active tenant in context -> fail closed
        assertThrows(AccessDeniedException.class, () -> service.get(1L));

        // Scoped to community 1 -> uses findByIdAndCommunityId
        when(repo.findByIdAndCommunityId(77L, 1L)).thenReturn(Optional.empty());
        assertThrows(com.manacommunity.api.exception.ResourceNotFoundException.class, () -> service.get(77L, 1L));

        FinanceCreditNoteDto dto = FinanceCreditNoteDto.builder().customerName("Flat A-101").status("Open").build();
        when(repo.save(any())).thenAnswer(inv -> {
            FinanceCreditNote cn = inv.getArgument(0);
            cn.setId(5L);
            return cn;
        });
        service.create(dto, 1L);
        verify(repo, atLeastOnce()).save(argThat(cn -> Long.valueOf(1L).equals(cn.getCommunityId())));
    }

    @Test
    void documentService_enforcesManagePermissionOnGrantAndRevoke() {
        DocumentRepository docRepo = mock(DocumentRepository.class);
        DocumentVersionRepository versionRepo = mock(DocumentVersionRepository.class);
        DocumentAccessGrantRepository grantRepo = mock(DocumentAccessGrantRepository.class);
        DocumentDownloadLogRepository logRepo = mock(DocumentDownloadLogRepository.class);
        DocumentS3Service s3 = mock(DocumentS3Service.class);
        DocumentScanService scan = mock(DocumentScanService.class);
        DocumentAccessService access = mock(DocumentAccessService.class);

        DocumentService service = new DocumentService(
                docRepo, versionRepo, grantRepo, logRepo, s3, scan, access, new MediaProperties());

        Document doc = new Document();
        doc.setId(10L);
        doc.setCommunityId(1L);
        doc.setOwnerUserId(99L);
        when(docRepo.findById(10L)).thenReturn(Optional.of(doc));
        when(access.canAccess(eq(doc), eq(20L), anyString(), eq("MANAGE"))).thenReturn(false);

        UserPrincipal intruder = principal(20L, 1L, "USER");
        DocumentAccessGrantRequest req = new DocumentAccessGrantRequest("USER", "20", "MANAGE", null);
        assertThrows(ResponseStatusException.class, () -> service.grantAccess(10L, req, intruder));

        DocumentAccessGrant grant = new DocumentAccessGrant();
        grant.setId(30L);
        grant.setDocumentId(10L);
        assertThrows(ResponseStatusException.class, () -> service.revokeAccess(10L, 30L, intruder));
    }

    @Test
    void tenancyWorkflowController_blocksCrossCommunityReadsAndMutations() {
        MoveOutSagaService sagaService = mock(MoveOutSagaService.class);
        DocumentVerificationService docService = mock(DocumentVerificationService.class);
        MoveSlotThrottlingService slotService = mock(MoveSlotThrottlingService.class);
        TenantRecordRepository tenantRepo = mock(TenantRecordRepository.class);
        MoveSlotRepository slotRepo = mock(MoveSlotRepository.class);

        TenancyWorkflowController ctrl = new TenancyWorkflowController(
                sagaService, docService, slotService, tenantRepo, slotRepo,
                mock(com.manacommunity.api.user.service.LoggedInUserService.class),
                mock(com.manacommunity.api.media.service.MediaService.class));
        UserPrincipal adminSoc1 = principal(10L, 1L, "ESTATE_MANAGER");

        TenantRecord t1 = TenantRecord.builder().id(1L).communityId(1L).tenantName("A").build();
        TenantRecord t2 = TenantRecord.builder().id(2L).communityId(2L).tenantName("B").build();
        when(tenantRepo.findAll()).thenReturn(List.of(t1, t2));
        when(tenantRepo.findById(2L)).thenReturn(Optional.of(t2));

        List<TenantRecord> visible = ctrl.getAllTenants(adminSoc1).getBody();
        assertNotNull(visible);
        assertEquals(1, visible.size());
        assertEquals(1L, visible.get(0).getCommunityId());

        assertThrows(AccessDeniedException.class, () -> ctrl.getTenant(adminSoc1, 2L));
        when(sagaService.resolveSagaCommunityId(88L)).thenReturn(2L);
        assertThrows(AccessDeniedException.class, () -> ctrl.executeMoveOut(adminSoc1, 88L));
    }

    @Test
    void guardStatsAndTempPasses_blockCrossCommunityCheckInAndUnauthorizedRevoke() {
        VisitorPassRepository visitorRepo = mock(VisitorPassRepository.class);
        SecurityIncidentRepository incidentRepo = mock(SecurityIncidentRepository.class);
        LoggedInUserService loggedIn = mock(LoggedInUserService.class);
        GuardStatsController guardCtrl = new GuardStatsController(visitorRepo, incidentRepo, loggedIn,
                mock(com.manacommunity.api.sync.GateTabletService.class));

        UserPrincipal guardSoc1 = principal(5L, 1L, "GUARD");
        Community soc2 = community(2L);
        VisitorPass soc2Pass = new VisitorPass();
        soc2Pass.setId(50L);
        soc2Pass.setCommunity(soc2);
        when(loggedIn.resolve(guardSoc1)).thenReturn(appUser(5L, community(1L), "9999900005"));
        when(visitorRepo.findById(50L)).thenReturn(Optional.of(soc2Pass));

        assertThrows(AccessDeniedException.class, () -> guardCtrl.checkInVisitor(50L, Map.of(), null, guardSoc1));

        TemporaryAccessTokenRepository tokenRepo = mock(TemporaryAccessTokenRepository.class);
        TemporaryAccessTokenService tokenService = new TemporaryAccessTokenService(tokenRepo);
        TemporaryAccessToken token = TemporaryAccessToken.builder()
                .id(12L).communityId(1L).createdByUserId(99L).tokenCode("TOK1")
                .validFrom(LocalDateTime.now().minusMinutes(5))
                .validUntil(LocalDateTime.now().plusHours(1))
                .maxUses(1).status("ACTIVE").build();
        when(tokenRepo.findByTokenCode("TOK1")).thenReturn(Optional.of(token));
        when(tokenRepo.findById(12L)).thenReturn(Optional.of(token));

        assertThrows(AccessDeniedException.class, () -> tokenService.verifyPass("TOK1", 2L));
        assertThrows(AccessDeniedException.class, () -> tokenService.revokePass(12L, 88L, 1L, false, false));
    }

    @Test
    void hrLeaveAndRbacControllers_requireManagerAccess() {
        HrLeaveService leaveService = mock(HrLeaveService.class);
        HrEmployeeService empService = mock(HrEmployeeService.class);
        HrOrganizationService orgService = mock(HrOrganizationService.class);
        LoggedInUserService loggedIn = mock(LoggedInUserService.class);
        HrRbacService rbacService = mock(HrRbacService.class);

        HrLeaveController leaveCtrl = new HrLeaveController(leaveService, empService, orgService, loggedIn);
        HrRbacController rbacCtrl = new HrRbacController(rbacService, empService, loggedIn,
                mock(com.manacommunity.api.hrm.repository.HrOrganizationRepository.class), mock(AppUserRepository.class));
        when(rbacService.roleOf(3L, 9L)).thenReturn(HrmRole.EMPLOYEE);

        UserPrincipal regularEmployee = principal(10L, 1L, "USER");
        when(loggedIn.resolve(regularEmployee)).thenReturn(appUser(10L, community(1L), "9999911111"));
        doThrow(new AccessDeniedException("Manager required")).when(empService).verifyManagerAccess(3L, 10L);
        doThrow(new AccessDeniedException("HR admin required")).when(empService).verifyHrAdmin(3L, 10L);
        doThrow(new AccessDeniedException("HR required")).when(empService).verifyHrAccess(3L, 10L);

        assertThrows(AccessDeniedException.class, () -> leaveCtrl.approveLeave(1L, 3L, null, regularEmployee));
        assertThrows(AccessDeniedException.class, () -> leaveCtrl.rejectLeave(1L, 3L, null, regularEmployee));
        assertThrows(AccessDeniedException.class, () -> leaveCtrl.l2ApproveLeave(1L, 3L, null, regularEmployee));
        assertThrows(AccessDeniedException.class,
                () -> rbacCtrl.grantRole(3L, Map.of("employeeId", 10L, "role", HrmRole.HR_ADMIN.name()), regularEmployee));
        assertThrows(AccessDeniedException.class, () -> rbacCtrl.revokeRole(3L, 9L, regularEmployee));
    }

    @Test
    void directoryController_masksPhonesForOtherResidentsAndRevealsToStaff() {
        AppUserRepository userRepo = mock(AppUserRepository.class);
        LoggedInUserService loggedIn = mock(LoggedInUserService.class);
        DirectoryController dirCtrl = new DirectoryController(userRepo, loggedIn);

        Community soc1 = community(1L);
        AppUser caller = appUser(10L, soc1, "9876500010");
        AppUser neighbor = appUser(20L, soc1, "9876543210");
        when(userRepo.findByCommunityId(1L)).thenReturn(List.of(caller, neighbor));

        UserPrincipal resident = principal(10L, 1L, "USER");
        when(loggedIn.resolve(resident)).thenReturn(caller);
        List<Map<String, Object>> residentView = dirCtrl.search(null, null, resident).getBody();
        assertNotNull(residentView);
        assertEquals("9876500010", residentView.get(0).get("phone"));
        assertEquals("******3210", residentView.get(1).get("phone"));

        UserPrincipal manager = principal(10L, 1L, "ESTATE_MANAGER");
        when(loggedIn.resolve(manager)).thenReturn(caller);
        List<Map<String, Object>> staffView = dirCtrl.search(null, null, manager).getBody();
        assertNotNull(staffView);
        assertEquals("9876543210", staffView.get(1).get("phone"));
    }

    @Test
    void concurrencyDrillController_enforcesPrincipalActorIdAndTenantOwnership() {
        AtomicGateApprovalService approvalService = mock(AtomicGateApprovalService.class);
        KeysetErpExportService exportService = mock(KeysetErpExportService.class);
        ConcurrencyDrillController ctrl = new ConcurrencyDrillController(approvalService, exportService);

        UserPrincipal residentSoc1 = principal(10L, 1L, "USER");
        when(approvalService.resolveApprovalCommunityId(5L)).thenReturn(2L);
        assertThrows(AccessDeniedException.class,
                () -> ctrl.decideApproval(residentSoc1, 5L,
                        Map.of("decision", "APPROVED", "actorId", 999L, "idempotencyKey", "k1")));

        when(approvalService.resolveApprovalCommunityId(6L)).thenReturn(1L);
        when(approvalService.decideApproval(6L, "APPROVED", 10L, "k2"))
                .thenReturn(ApprovalDecisionResult.builder().approvalId(6L).status("APPROVED").version(2).build());
        ctrl.decideApproval(residentSoc1, 6L,
                Map.of("decision", "APPROVED", "actorId", 999L, "idempotencyKey", "k2"));
        verify(approvalService).decideApproval(6L, "APPROVED", 10L, "k2");
    }
}
