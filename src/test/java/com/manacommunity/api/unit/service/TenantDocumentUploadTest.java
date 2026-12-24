package com.manacommunity.api.unit.service;

import com.manacommunity.api.media.dto.MediaResponse;
import com.manacommunity.api.media.service.MediaService;
import com.manacommunity.api.tenancy.controller.TenancyWorkflowController;
import com.manacommunity.api.tenancy.entity.TenantDocument;
import com.manacommunity.api.tenancy.repository.MoveSlotRepository;
import com.manacommunity.api.tenancy.repository.TenantRecordRepository;
import com.manacommunity.api.tenancy.service.DocumentVerificationService;
import com.manacommunity.api.tenancy.service.MoveOutSagaService;
import com.manacommunity.api.tenancy.service.MoveSlotThrottlingService;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@DisplayName("Tenant KYC documents are uploaded with their file")
class TenantDocumentUploadTest {

    @Test
    void requiresTheSocietysOwnFile() {
        MoveOutSagaService saga = mock(MoveOutSagaService.class);
        DocumentVerificationService docs = mock(DocumentVerificationService.class);
        MediaService media = mock(MediaService.class);
        TenancyWorkflowController controller = new TenancyWorkflowController(saga, docs, mock(MoveSlotThrottlingService.class),
                mock(TenantRecordRepository.class), mock(MoveSlotRepository.class), mock(LoggedInUserService.class), media);
        UserPrincipal admin = mock(UserPrincipal.class);
        when(admin.getCommunityId()).thenReturn(1L);
        when(admin.getAuthorities()).thenReturn(java.util.List.of());
        when(saga.resolveTenantCommunityId(7L)).thenReturn(1L);

        assertThatThrownBy(() -> controller.uploadDocument(admin,
                new TenancyWorkflowController.DocumentUploadRequest(7L, TenantDocument.DocumentType.AADHAAR, "a.pdf", null, null)))
                .isInstanceOf(IllegalArgumentException.class);

        UUID other = UUID.randomUUID();
        when(media.getById(other, 1L)).thenThrow(new com.manacommunity.api.exception.ResourceNotFoundException("Media", other.toString()));
        assertThatThrownBy(() -> controller.uploadDocument(admin,
                new TenancyWorkflowController.DocumentUploadRequest(7L, TenantDocument.DocumentType.AADHAAR, "a.pdf", null, other)))
                .isInstanceOf(com.manacommunity.api.exception.ResourceNotFoundException.class);

        UUID mine = UUID.randomUUID();
        MediaResponse file = MediaResponse.builder().originalFileName("aadhaar-front.pdf").fileSize(120_000L).build();
        when(media.getById(mine, 1L)).thenReturn(file);
        controller.uploadDocument(admin, new TenancyWorkflowController.DocumentUploadRequest(7L, TenantDocument.DocumentType.AADHAAR, "ignored.pdf", null, mine));
        verify(docs).uploadDocument(eq(7L), eq(TenantDocument.DocumentType.AADHAAR), eq("aadhaar-front.pdf"), eq(120_000L), isNull(), eq(mine));
    }
}
