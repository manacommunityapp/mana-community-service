package com.manacommunity.api.document.service;

import com.manacommunity.api.document.entity.DocScanStatus;
import com.manacommunity.api.document.entity.DocumentVersion;
import com.manacommunity.api.document.repository.DocumentVersionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.time.Instant;

/**
 * Fail-closed scan handoff. Until a content scanner is configured, documents stay
 * unavailable for download and can only be released after a trusted scan callback.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class DocumentScanService {

    private final DocumentVersionRepository versionRepo;

    @Async
    public void scanAsync(Long versionId) {
        DocumentVersion version = versionRepo.findById(versionId).orElse(null);
        if (version == null) return;
        version.setScanStatus(DocScanStatus.SCAN_FAILED);
        version.setScanCompletedAt(Instant.now());
        versionRepo.save(version);
        log.warn("[DocScan] No content scanner configured; version {} remains blocked", versionId);
    }
}
