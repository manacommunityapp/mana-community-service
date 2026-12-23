package com.manacommunity.api.hrm.repository;

import com.manacommunity.api.hrm.entity.HrEmployeeDocument;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;

public interface HrEmployeeDocumentRepository extends JpaRepository<HrEmployeeDocument, Long> {

    List<HrEmployeeDocument> findByEmployeeId(Long employeeId);

    List<HrEmployeeDocument> findByOrganizationIdAndExpiryDateBefore(Long organizationId, LocalDate date);

    java.util.Optional<HrEmployeeDocument> findByIdAndOrganizationId(Long id, Long organizationId);

    /** Documents expiring in the window whose reminder stage is still below {@code stage}. */
    List<HrEmployeeDocument> findByExpiryDateBetweenAndExpiryReminderStageLessThan(LocalDate from, LocalDate to, Integer stage);

    /** Claims an expiry reminder stage for one document; 1 for the caller that wins, 0 otherwise. */
    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.transaction.annotation.Transactional
    @org.springframework.data.jpa.repository.Query("UPDATE HrEmployeeDocument d SET d.expiryReminderStage = :stage "
            + "WHERE d.id = :id AND d.expiryReminderStage < :stage")
    int claimExpiryReminder(@org.springframework.data.repository.query.Param("id") Long id,
                            @org.springframework.data.repository.query.Param("stage") Integer stage);
}
