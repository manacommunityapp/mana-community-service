package com.manacommunity.api.finance.repository;

import com.manacommunity.api.finance.entity.RechargeTransaction;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface RechargeTransactionRepository extends JpaRepository<RechargeTransaction, Long> {
    Optional<RechargeTransaction> findByTransactionIdAndUserId(String transactionId, Long userId);
    List<RechargeTransaction> findByUserIdOrderByCreatedAtDesc(Long userId);
}
