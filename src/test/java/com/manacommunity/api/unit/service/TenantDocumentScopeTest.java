package com.manacommunity.api.unit.service;

import com.manacommunity.api.tenancy.entity.TenantDocument;
import com.manacommunity.api.tenancy.entity.TenantRecord;
import com.manacommunity.api.tenancy.repository.TenantDocumentRepository;
import com.manacommunity.api.tenancy.repository.TenantRecordRepository;
import com.manacommunity.api.tenancy.service.DocumentVerificationService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@DisplayName("Tenant document pipeline shows only the caller's society")
class TenantDocumentScopeTest {

    @Test
    void scoped() {
        TenantDocumentRepository docs = mock(TenantDocumentRepository.class);
        TenantRecordRepository tenants = mock(TenantRecordRepository.class);
        DocumentVerificationService service = new DocumentVerificationService(docs, tenants);
        when(tenants.findAll()).thenReturn(List.of(
                TenantRecord.builder().id(1L).communityId(1L).build(),
                TenantRecord.builder().id(2L).communityId(2L).build()));
        TenantDocument mine = TenantDocument.builder().id(10L).tenantRecordId(1L).documentType(TenantDocument.DocumentType.AADHAAR)
                .verificationStatus(TenantDocument.VerificationStatus.MC_REVIEW_PENDING).documentExpiryDate(LocalDate.now().plusDays(5)).build();
        TenantDocument theirs = TenantDocument.builder().id(11L).tenantRecordId(2L).documentType(TenantDocument.DocumentType.AADHAAR)
                .verificationStatus(TenantDocument.VerificationStatus.MC_REVIEW_PENDING).documentExpiryDate(LocalDate.now().plusDays(5)).build();
        when(docs.findAll()).thenReturn(List.of(mine, theirs));
        when(docs.findPendingMcReview()).thenReturn(List.of(mine, theirs));
        when(docs.findExpiringDocuments(any())).thenReturn(List.of(mine, theirs));

        var summary = service.getPipelineSummary(1L);
        assertThat(summary.documents()).containsExactly(mine);
        assertThat(summary.pendingMcReview()).isEqualTo(1);
        assertThat(service.checkExpiryAlerts(1L)).extracting(DocumentVerificationService.ExpiryAlert::documentId).containsExactly(10L);
        assertThat(service.getPipelineSummary(null).documents()).hasSize(2);
    }
}
