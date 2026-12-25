package com.manacommunity.api.unit.controller;

import com.manacommunity.api.analytics.model.CommunityInsight;
import com.manacommunity.api.analytics.repository.CommunityInsightRepository;
import com.manacommunity.api.cfbos.dashboard.dto.CommunityFinanceSummaryResponse;
import com.manacommunity.api.cfbos.dashboard.service.CommunityFinanceDashboardService;
import com.manacommunity.api.controller.CposAliasController;
import com.manacommunity.api.document.entity.DocAccessLevel;
import com.manacommunity.api.document.entity.Document;
import com.manacommunity.api.document.entity.DocumentCategory;
import com.manacommunity.api.document.entity.DocumentStatus;
import com.manacommunity.api.document.repository.DocumentRepository;
import com.manacommunity.api.governance.entity.NocRequest;
import com.manacommunity.api.governance.repository.NocRequestRepository;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.model.CposCrmUnit;
import com.manacommunity.api.repository.CposCrmUnitRepository;
import com.manacommunity.api.resident.model.CommunityFlat;
import com.manacommunity.api.resident.repository.CommunityFlatRepository;
import com.manacommunity.api.tenancy.entity.TenantDocument;
import com.manacommunity.api.tenancy.entity.TenantRecord;
import com.manacommunity.api.tenancy.repository.TenantDocumentRepository;
import com.manacommunity.api.tenancy.repository.TenantRecordRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("CposAliasController Wired Endpoints")
class CposAliasControllerTest {

    @Mock LoggedInUserService loggedInUserService;
    @Mock NocRequestRepository nocRequestRepository;
    @Mock CommunityFlatRepository communityFlatRepository;
    @Mock CposCrmUnitRepository crmUnitRepository;
    @Mock TenantRecordRepository tenantRecordRepository;
    @Mock TenantDocumentRepository tenantDocumentRepository;
    @Mock DocumentRepository documentRepository;
    @Mock CommunityInsightRepository communityInsightRepository;
    @Mock CommunityFinanceDashboardService financeDashboardService;

    @InjectMocks CposAliasController controller;

    private final Community society = Community.builder().id(1L).name("Green Meadows").build();
    private AppUser admin;
    private UserPrincipal principal;

    @BeforeEach
    void setUp() {
        admin = mock(AppUser.class);
        principal = mock(UserPrincipal.class);
        lenient().when(admin.getId()).thenReturn(42L);
        lenient().when(admin.getFullName()).thenReturn("Admin User");
        lenient().when(admin.getFlatNo()).thenReturn("A-101");
        lenient().when(admin.getRole()).thenReturn("ADMIN");
        lenient().when(admin.getCommunity()).thenReturn(society);
        lenient().when(loggedInUserService.resolve(principal)).thenReturn(admin);
    }

    @Test
    void returnsRealNocsFinanceDocumentsAndInsights() {
        when(nocRequestRepository.findByCommunityIdOrderByCreatedAtDesc(1L)).thenReturn(List.of(
                NocRequest.builder().id(5L).communityId(1L).residentId(42L).nocType("MOVE_IN")
                        .description("Unit A-101 | Date: 2026-12-30").status("PENDING").nocNumber("NOC-1").build()
        ));
        when(nocRequestRepository.save(any(NocRequest.class))).thenAnswer(inv -> {
            NocRequest n = inv.getArgument(0);
            n.setId(6L);
            return n;
        });
        when(financeDashboardService.getSummary(1L)).thenReturn(CommunityFinanceSummaryResponse.builder()
                .communityId(1L)
                .totalBilled(new BigDecimal("100000"))
                .totalCollected(new BigDecimal("85000"))
                .totalOutstanding(new BigDecimal("15000"))
                .totalExpenses(new BigDecimal("25000"))
                .collectionPercent(85)
                .overdueInvoices(2)
                .period("DEC 2026")
                .build());
        Document doc = new Document();
        doc.setId(9L);
        doc.setCommunityId(1L);
        doc.setTitle("Society Bye-Laws");
        doc.setCategory(DocumentCategory.GOVERNANCE_RECORD);
        doc.setAccessLevel(DocAccessLevel.COMMUNITY);
        doc.setStatus(DocumentStatus.ACTIVE);
        when(documentRepository.findByCommunityIdAndStatusNot(1L, DocumentStatus.DELETED)).thenReturn(List.of(doc));

        CommunityInsight insight = new CommunityInsight();
        insight.setInsightType("RENTAL_YIELD");
        insight.setTitle("Strong 3BHK Demand");
        insight.setDescription("Occupancy reached 94%.");
        insight.setRecommendation("Adjust renewal rates by 5%.");
        insight.setMetricValue(new BigDecimal("92"));
        when(communityInsightRepository.findByCommunityIdAndDismissedFalseOrderBySeverityAscGeneratedAtDesc(1L))
                .thenReturn(List.of(insight));

        Map<?, ?> nocs = (Map<?, ?>) controller.getNocs(0, 20, principal).getBody();
        assertThat((List<?>) nocs.get("content")).hasSize(1);

        Map<?, ?> createdNoc = (Map<?, ?>) controller.requestNoc(
                Map.of("unitNumber", "B-404", "type", "MOVE_OUT", "scheduledDate", "2026-12-31"),
                principal).getBody();
        assertThat(createdNoc.get("id")).isEqualTo("6");
        assertThat(createdNoc.get("type")).isEqualTo("MOVE_OUT");

        Map<?, ?> finance = (Map<?, ?>) controller.getFinanceSummary(principal).getBody();
        assertThat(finance.get("collected")).isEqualTo(new BigDecimal("85000"));
        assertThat(finance.get("netCashflow")).isEqualTo(new BigDecimal("60000"));

        Map<?, ?> docs = (Map<?, ?>) controller.getDocuments(0, 20, principal).getBody();
        assertThat((List<?>) docs.get("content")).hasSize(1);

        Map<?, ?> ai = (Map<?, ?>) controller.getAiInsights(principal).getBody();
        assertThat((List<?>) ai.get("insights")).hasSize(1);
    }

    @Test
    void aggregatesUnitsTowersPropertiesAndTenantKyc() {
        TenantRecord tr = TenantRecord.builder()
                .id(77L).communityId(1L).ownerId(42L).flatNumber("A-101").towerName("Tower A")
                .tenantName("Neha Gupta").tenantPhone("9988776655")
                .leaseStartDate(LocalDate.of(2026, 1, 1)).leaseEndDate(LocalDate.of(2026, 12, 31))
                .monthlyRent(new BigDecimal("35000")).depositAmount(new BigDecimal("100000"))
                .status(TenantRecord.TenantStatus.ACTIVE).kycStatus(TenantRecord.KycStatus.APPROVED).build();
        when(tenantRecordRepository.findByOwnerIdAndStatusNot(42L, TenantRecord.TenantStatus.MOVED_OUT))
                .thenReturn(List.of(tr));
        when(tenantRecordRepository.findByCommunityIdAndStatus(1L, TenantRecord.TenantStatus.ACTIVE))
                .thenReturn(List.of(tr));
        when(tenantRecordRepository.findByCommunityIdOrderByCreatedAtDesc(1L)).thenReturn(List.of(tr));
        when(tenantDocumentRepository.findByTenantRecordIdIn(List.of(77L))).thenReturn(List.of(
                TenantDocument.builder().id(301L).tenantRecordId(77L)
                        .documentType(TenantDocument.DocumentType.AADHAAR)
                        .verificationStatus(TenantDocument.VerificationStatus.APPROVED)
                        .originalFileName("aadhaar.pdf").build()
        ));
        when(crmUnitRepository.findByCommunityIdOrderByProjectNameAscTowerAscFloorNumberAscUnitNumberAsc(1L))
                .thenReturn(List.of(
                        CposCrmUnit.builder().id(11L).community(society).projectName("Phase 1").tower("Tower A")
                                .floorNumber(1).unitNumber("A-101").status("SOLD").build(),
                        CposCrmUnit.builder().id(12L).community(society).projectName("Phase 1").tower("Tower A")
                                .floorNumber(2).unitNumber("A-201").status("AVAILABLE").build()
                ));
        when(communityFlatRepository.findByCommunityId(1L)).thenReturn(List.of(
                CommunityFlat.builder().id(21L).community(society).towerBlock("Tower B")
                        .floorNumber(3).flatNumber("B-301").verificationStatus("VERIFIED").build()
        ));

        List<?> myProps = (List<?>) controller.getMyProperties(principal).getBody();
        assertThat(myProps).hasSize(1);

        Map<?, ?> units = (Map<?, ?>) controller.getUnits(null, null, 0, 50, principal).getBody();
        assertThat((List<?>) units.get("content")).hasSize(3);

        Map<?, ?> towers = (Map<?, ?>) controller.getTowersSummary(principal).getBody();
        assertThat(towers.get("totalTowers")).isEqualTo(2);
        assertThat(towers.get("totalUnits")).isEqualTo(3);

        Map<?, ?> kyc = (Map<?, ?>) controller.getTenantsKyc(0, 20, principal).getBody();
        assertThat((List<?>) kyc.get("content")).hasSize(1);

        Map<?, ?> kycSummary = (Map<?, ?>) controller.getTenantsKycSummary(principal).getBody();
        assertThat(kycSummary.get("totalTenants")).isEqualTo(1);
        assertThat(kycSummary.get("fullyVerified")).isEqualTo(1L);
    }
}
