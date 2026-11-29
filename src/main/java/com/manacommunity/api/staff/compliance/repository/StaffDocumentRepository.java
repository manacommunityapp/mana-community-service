package com.manacommunity.api.staff.compliance.repository;

import com.manacommunity.api.staff.compliance.entity.StaffDocument;
import com.manacommunity.api.staff.enums.StaffDocumentType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface StaffDocumentRepository extends JpaRepository<StaffDocument, Long> {
    List<StaffDocument> findByStaffIdAndStatus(Long staffId, String status);
    Optional<StaffDocument> findByStaffIdAndDocumentTypeAndStatus(Long staffId, StaffDocumentType type, String status);
    @Query("SELECT d FROM StaffDocument d WHERE d.status = 'ACTIVE' AND d.expiryDate <= :cutoff AND d.expiryAlertSent30d = FALSE")
    List<StaffDocument> findExpiringSoon30d(@Param("cutoff") LocalDate cutoff);
    @Query("SELECT d FROM StaffDocument d WHERE d.status = 'ACTIVE' AND d.expiryDate <= :cutoff AND d.expiryAlertSent7d = FALSE")
    List<StaffDocument> findExpiringSoon7d(@Param("cutoff") LocalDate cutoff);
    @Query("SELECT d FROM StaffDocument d WHERE d.status = 'ACTIVE' AND d.expiryDate < :today")
    List<StaffDocument> findExpiredDocuments(@Param("today") LocalDate today);
}
