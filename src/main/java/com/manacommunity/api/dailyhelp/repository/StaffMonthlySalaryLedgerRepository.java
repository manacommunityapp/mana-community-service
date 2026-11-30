package com.manacommunity.api.dailyhelp.repository;

import com.manacommunity.api.dailyhelp.entity.StaffMonthlySalaryLedger;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface StaffMonthlySalaryLedgerRepository extends JpaRepository<StaffMonthlySalaryLedger, Long> {
    Optional<StaffMonthlySalaryLedger> findByContract_IdAndBillingMonth(Long contractId, String billingMonth);
    List<StaffMonthlySalaryLedger> findByContract_Community_IdAndContract_FlatIdAndBillingMonth(
            Long communityId, Long flatId, String billingMonth);
}
