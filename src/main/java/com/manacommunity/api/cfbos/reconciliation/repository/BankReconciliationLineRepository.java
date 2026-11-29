package com.manacommunity.api.cfbos.reconciliation.repository;

import com.manacommunity.api.cfbos.reconciliation.entity.BankReconciliationLine;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface BankReconciliationLineRepository extends JpaRepository<BankReconciliationLine, Long> {

    List<BankReconciliationLine> findByReconciliationId(Long reconciliationId);

    List<BankReconciliationLine> findByReconciliationIdAndStatus(
            Long reconciliationId, BankReconciliationLine.LineStatus status);

    @Query("SELECT COUNT(l) FROM BankReconciliationLine l WHERE l.reconciliation.id = :id AND l.status = 'UNMATCHED'")
    long countUnmatchedByReconciliationId(@Param("id") Long reconciliationId);
}
