package com.manacommunity.api.cfbos.reconciliation.repository;

import com.manacommunity.api.cfbos.reconciliation.entity.BankReconciliation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Repository
public interface BankReconciliationRepository extends JpaRepository<BankReconciliation, Long> {

    List<BankReconciliation> findByCommunityIdOrderByPeriodEndDesc(Long communityId);

    Optional<BankReconciliation> findByBankAccountIdAndPeriodStartAndPeriodEnd(
            Long bankAccountId, LocalDate periodStart, LocalDate periodEnd);

    List<BankReconciliation> findByBankAccountIdOrderByPeriodEndDesc(Long bankAccountId);
}
