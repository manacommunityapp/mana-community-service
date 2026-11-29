package com.manacommunity.api.staff.compliance.service;

import com.manacommunity.api.staff.compliance.entity.StaffDocument;
import com.manacommunity.api.staff.compliance.repository.StaffDocumentRepository;
import com.manacommunity.api.staff.enums.PoliceVerificationStatus;
import com.manacommunity.api.staff.enums.StaffDocumentType;
import com.manacommunity.api.staff.entity.Staff;
import com.manacommunity.api.staff.enums.StaffStatus;
import com.manacommunity.api.staff.repository.StaffRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
public class StaffDocumentComplianceService {

    private final StaffDocumentRepository documentRepository;
    private final StaffRepository staffRepository;

    @Transactional
    public StaffDocument uploadDocument(Long staffId, Long communityId, StaffDocumentType documentType,
                                         LocalDate issuedDate, LocalDate expiryDate, String documentUrl) {
        StaffDocument doc = new StaffDocument();
        doc.setStaffId(staffId);
        doc.setCommunityId(communityId);
        doc.setDocumentType(documentType);
        doc.setIssuedDate(issuedDate);
        doc.setExpiryDate(expiryDate);
        doc.setDocumentUrl(documentUrl);
        doc.setStatus("ACTIVE");
        doc.setUploadedAt(LocalDateTime.now());
        return documentRepository.save(doc);
    }

    @Transactional
    public void verifyDocument(Long documentId, Long verifiedBy) {
        documentRepository.findById(documentId).ifPresent(doc -> {
            doc.setVerifiedBy(verifiedBy);
            doc.setVerifiedAt(LocalDateTime.now());
            documentRepository.save(doc);
        });
    }

    public boolean isEligibleForShiftAssignment(Long staffId) {
        Staff staff = staffRepository.findById(staffId).orElse(null);
        if (staff == null || staff.getStatus() == StaffStatus.COMPLIANCE_HOLD) return false;
        if (staff.getPoliceVerificationStatus() != null
                && staff.getPoliceVerificationStatus() != PoliceVerificationStatus.VERIFIED) {
            return false;
        }
        return true;
    }

    @Transactional
    public void setComplianceHold(Long staffId, String reason) {
        staffRepository.findById(staffId).ifPresent(staff -> {
            staff.setStatus(StaffStatus.COMPLIANCE_HOLD);
            staffRepository.save(staff);
        });
    }

    public List<StaffDocument> getActiveDocuments(Long staffId) {
        return documentRepository.findByStaffIdAndStatus(staffId, "ACTIVE");
    }
}
