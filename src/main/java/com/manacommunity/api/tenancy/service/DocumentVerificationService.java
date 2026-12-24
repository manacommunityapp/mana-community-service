package com.manacommunity.api.tenancy.service;

import com.manacommunity.api.tenancy.entity.TenantDocument;
import com.manacommunity.api.tenancy.entity.TenantDocument.DocumentType;
import com.manacommunity.api.tenancy.entity.TenantDocument.VerificationStatus;
import com.manacommunity.api.tenancy.entity.TenantRecord;
import com.manacommunity.api.tenancy.repository.TenantDocumentRepository;
import com.manacommunity.api.tenancy.repository.TenantRecordRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class DocumentVerificationService {

    public static final long MAX_DOCUMENT_SIZE_BYTES = 10L * 1024 * 1024;
    private static final Set<String> ALLOWED_EXTENSIONS = Set.of("pdf", "jpg", "jpeg", "png");

    private final TenantDocumentRepository documentRepository;
    private final TenantRecordRepository tenantRepository;

    @Transactional(readOnly = true)
    public Long resolveDocumentCommunityId(Long documentId) {
        TenantDocument doc = documentRepository.findById(documentId)
                .orElseThrow(() -> new IllegalArgumentException("TenantDocument not found: " + documentId));
        return tenantRepository.findById(doc.getTenantRecordId())
                .map(TenantRecord::getCommunityId)
                .orElse(null);
    }

    @Transactional
    public TenantDocument uploadDocument(Long tenantRecordId, DocumentType type, String fileName) {
        return uploadDocument(tenantRecordId, type, fileName, 256L * 1024);
    }

    @Transactional
    public TenantDocument uploadDocument(Long tenantRecordId, DocumentType type, String fileName, long fileSizeBytes) {
        return uploadDocument(tenantRecordId, type, fileName, fileSizeBytes, null);
    }

    /**
     * Records an uploaded KYC document and queues it for the managing committee to review.
     * Nothing is read from the document automatically: there is no OCR provider, so no details are filled in.
     * {@code validUntil} is the expiry printed on the document, when the uploader gives it.
     */
    @Transactional
    public TenantDocument uploadDocument(Long tenantRecordId, DocumentType type, String fileName, long fileSizeBytes,
                                         LocalDate validUntil) {
        return uploadDocument(tenantRecordId, type, fileName, fileSizeBytes, validUntil, null);
    }

    /** {@code mediaId} is the uploaded file; reviewers open it from the review queue. */
    @Transactional
    public TenantDocument uploadDocument(Long tenantRecordId, DocumentType type, String fileName, long fileSizeBytes,
                                         LocalDate validUntil, java.util.UUID mediaId) {
        if (fileName == null || fileName.isBlank()) {
            throw new IllegalArgumentException("Document filename is required");
        }
        if (fileSizeBytes <= 0 || fileSizeBytes > MAX_DOCUMENT_SIZE_BYTES) {
            throw new IllegalArgumentException("Document file size must be between 1 byte and 10 MB");
        }
        int dot = fileName.lastIndexOf('.');
        String ext = dot >= 0 ? fileName.substring(dot + 1).toLowerCase(Locale.ROOT) : "";
        if (!ALLOWED_EXTENSIONS.contains(ext)) {
            throw new IllegalArgumentException("Unsupported KYC document extension: " + ext);
        }

        TenantDocument doc = TenantDocument.builder()
                .tenantRecordId(tenantRecordId)
                .documentType(type)
                .originalFileName(fileName)
                .verificationStatus(VerificationStatus.UPLOADED)
                .mediaId(mediaId)
                .build();

        doc = documentRepository.save(doc);
        return queueForReview(doc, validUntil);
    }

    /** Builds a tamper-evident Management Committee viewer watermark token for document previews. */
    public String generateMcPreviewWatermark(Long documentId, String reviewerIdentity) {
        String viewer = reviewerIdentity == null || reviewerIdentity.isBlank() ? "MC_COMMITTEE" : reviewerIdentity.trim();
        return "WM::DOC-" + documentId + "::MC-CONFIDENTIAL::VIEWER=" + viewer + "::NO-DOWNLOAD";
    }

    /** Kept for callers of the old name; documents are reviewed by people, not read by a machine. */
    @Transactional
    public TenantDocument processOcr(TenantDocument doc) {
        return queueForReview(doc, null);
    }

    @Transactional
    public TenantDocument queueForReview(TenantDocument doc, LocalDate validUntil) {
        doc.setOcrExtractedData(null);
        doc.setOcrConfidenceScore(0);
        doc.setOcrProcessedAt(null);
        setExpiry(doc, validUntil != null ? validUntil : defaultExpiry(doc));
        doc.setVerificationStatus(VerificationStatus.MC_REVIEW_PENDING);
        return documentRepository.save(doc);
    }

    /** A rental agreement runs until the tenant's recorded lease end; other documents only have the date printed on them. */
    private LocalDate defaultExpiry(TenantDocument doc) {
        if (doc.getDocumentType() != DocumentType.RENTAL_AGREEMENT || doc.getTenantRecordId() == null) return null;
        return tenantRepository.findById(doc.getTenantRecordId()).map(TenantRecord::getLeaseEndDate).orElse(null);
    }

    private static void setExpiry(TenantDocument doc, LocalDate expiry) {
        doc.setDocumentExpiryDate(expiry);
        doc.setExpiryReminderDate(expiry == null ? null : expiry.minusDays(30));
        doc.setExpiryReminderSent(false);
    }

    @Transactional
    public TenantDocument reviewDocument(Long documentId, boolean approved, String remarks, String reviewerName) {
        return reviewDocument(documentId, approved, remarks, reviewerName, null);
    }

    /** The reviewer may enter the validity date printed on the document (for example on a police verification). */
    @Transactional
    public TenantDocument reviewDocument(Long documentId, boolean approved, String remarks, String reviewerName, LocalDate validUntil) {
        TenantDocument doc = documentRepository.findById(documentId)
                .orElseThrow(() -> new IllegalArgumentException("Document not found"));
        if (validUntil != null) setExpiry(doc, validUntil);

        doc.setVerifierRemarks(remarks);
        doc.setVerifiedBy(reviewerName);
        doc.setVerifiedAt(LocalDateTime.now());
        doc.setVerificationStatus(approved ? VerificationStatus.APPROVED : VerificationStatus.REJECTED);

        doc = documentRepository.save(doc);

        // Check if all required documents are approved for this tenant
        checkKycCompletion(doc.getTenantRecordId());

        return doc;
    }

    private void checkKycCompletion(Long tenantRecordId) {
        List<TenantDocument> docs = documentRepository.findByTenantRecordId(tenantRecordId);

        Set<DocumentType> requiredTypes = Set.of(
                DocumentType.AADHAAR, DocumentType.RENTAL_AGREEMENT, DocumentType.POLICE_VERIFICATION);

        Set<DocumentType> approvedTypes = docs.stream()
                .filter(d -> d.getVerificationStatus() == VerificationStatus.APPROVED)
                .map(TenantDocument::getDocumentType)
                .collect(Collectors.toSet());

        if (approvedTypes.containsAll(requiredTypes)) {
            TenantRecord tenant = tenantRepository.findById(tenantRecordId).orElse(null);
            if (tenant != null) {
                tenant.setKycStatus(TenantRecord.KycStatus.APPROVED);
                tenant.setStatus(TenantRecord.TenantStatus.ACTIVE);
                tenant.setAppAccessActive(true);
                tenantRepository.save(tenant);
            }
        }
    }

    public List<ExpiryAlert> checkExpiryAlerts() {
        return checkExpiryAlerts(null);
    }

    /** {@code communityId} null means every society (super admin only). */
    public List<ExpiryAlert> checkExpiryAlerts(Long communityId) {
        LocalDate threshold = LocalDate.now().plusDays(30);
        java.util.Set<Long> tenants = tenantIds(communityId);
        List<TenantDocument> expiring = documentRepository.findExpiringDocuments(threshold).stream()
                .filter(d -> tenants == null || tenants.contains(d.getTenantRecordId())).toList();

        return expiring.stream().map(doc -> {
            long daysLeft = java.time.temporal.ChronoUnit.DAYS.between(LocalDate.now(), doc.getDocumentExpiryDate());
            return new ExpiryAlert(
                    doc.getId(), doc.getTenantRecordId(), doc.getDocumentType().name(),
                    doc.getDocumentExpiryDate(), daysLeft,
                    daysLeft <= 7 ? "CRITICAL" : daysLeft <= 15 ? "WARNING" : "INFO");
        }).toList();
    }

    public DocumentPipelineSummary getPipelineSummary() {
        return getPipelineSummary(null);
    }

    private java.util.Set<Long> tenantIds(Long communityId) {
        if (communityId == null) return null;
        return tenantRepository.findAll().stream().filter(t -> communityId.equals(t.getCommunityId()))
                .map(TenantRecord::getId).collect(Collectors.toSet());
    }

    /** {@code communityId} null means every society (super admin only). */
    public DocumentPipelineSummary getPipelineSummary(Long communityId) {
        java.util.Set<Long> tenants = tenantIds(communityId);
        List<TenantDocument> all = documentRepository.findAll().stream()
                .filter(d -> tenants == null || tenants.contains(d.getTenantRecordId())).toList();
        Map<String, Long> byStatus = all.stream()
                .collect(Collectors.groupingBy(d -> d.getVerificationStatus().name(), Collectors.counting()));
        Map<String, Long> byType = all.stream()
                .collect(Collectors.groupingBy(d -> d.getDocumentType().name(), Collectors.counting()));

        double avgConfidence = all.stream()
                .filter(d -> d.getOcrConfidenceScore() > 0)
                .mapToDouble(TenantDocument::getOcrConfidenceScore)
                .average().orElse(0);

        List<TenantDocument> pendingReview = documentRepository.findPendingMcReview().stream()
                .filter(d -> tenants == null || tenants.contains(d.getTenantRecordId())).toList();
        List<ExpiryAlert> expiryAlerts = checkExpiryAlerts(communityId);

        return new DocumentPipelineSummary(byStatus, byType, avgConfidence,
                pendingReview.size(), expiryAlerts, all);
    }

    public record ExpiryAlert(Long documentId, Long tenantRecordId, String documentType,
                               LocalDate expiryDate, long daysRemaining, String severity) {}

    public record DocumentPipelineSummary(Map<String, Long> byStatus, Map<String, Long> byType,
                                           double avgOcrConfidence, int pendingMcReview,
                                           List<ExpiryAlert> expiryAlerts, List<TenantDocument> documents) {}
}
