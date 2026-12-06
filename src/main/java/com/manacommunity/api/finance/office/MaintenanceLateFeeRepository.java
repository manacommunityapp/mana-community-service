package com.manacommunity.api.finance.office;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;

public interface MaintenanceLateFeeRepository extends JpaRepository<MaintenanceLateFee, Long> {

    boolean existsBySourceInvoiceId(Long sourceInvoiceId);

    List<MaintenanceLateFee> findByCommunityIdAndAssessedOnBetweenOrderByAssessedOnDesc(Long communityId, LocalDate from, LocalDate to);
}
