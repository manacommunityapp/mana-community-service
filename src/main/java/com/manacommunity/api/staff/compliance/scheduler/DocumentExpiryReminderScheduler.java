package com.manacommunity.api.staff.compliance.scheduler;

import com.manacommunity.api.staff.compliance.entity.StaffDocument;
import com.manacommunity.api.staff.compliance.repository.StaffDocumentRepository;
import com.manacommunity.api.staff.compliance.service.StaffDocumentComplianceService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDate;
import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class DocumentExpiryReminderScheduler {

    private final StaffDocumentRepository documentRepository;
    private final StaffDocumentComplianceService complianceService;

    @Scheduled(cron = "0 0 8 * * *")
    @Transactional
    public void processDocumentExpiry() {
        LocalDate today = LocalDate.now();
        List<StaffDocument> expiring30d = documentRepository.findExpiringSoon30d(today.plusDays(30));
        for (StaffDocument doc : expiring30d) {
            log.info("30-day expiry alert for staff {} document {}", doc.getStaffId(), doc.getDocumentType());
            doc.setExpiryAlertSent30d(true);
            documentRepository.save(doc);
        }

        List<StaffDocument> expiring7d = documentRepository.findExpiringSoon7d(today.plusDays(7));
        for (StaffDocument doc : expiring7d) {
            log.info("7-day expiry escalation for staff {} document {}", doc.getStaffId(), doc.getDocumentType());
            doc.setExpiryAlertSent7d(true);
            documentRepository.save(doc);
        }

        List<StaffDocument> expired = documentRepository.findExpiredDocuments(today);
        for (StaffDocument doc : expired) {
            doc.setStatus("EXPIRED");
            documentRepository.save(doc);
            complianceService.setComplianceHold(doc.getStaffId(), "Document expired: " + doc.getDocumentType());
        }
    }
}
