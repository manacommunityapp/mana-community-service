package com.manacommunity.api.finance.repository;

import com.manacommunity.api.finance.entity.FinanceReceipt;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface FinanceReceiptRepository extends JpaRepository<FinanceReceipt, Long> {
    List<FinanceReceipt> findByCommunityIdAndReceiptTypeOrderByReceiptDateDesc(Long communityId, FinanceReceipt.ReceiptType type);
    List<FinanceReceipt> findByCommunityIdOrderByReceiptDateDesc(Long communityId);
    Optional<FinanceReceipt> findByIdAndCommunityId(Long id, Long communityId);
    boolean existsByIdAndCommunityId(Long id, Long communityId);
    List<FinanceReceipt> findByReceiptTypeOrderByReceiptDateDesc(FinanceReceipt.ReceiptType type);
    List<FinanceReceipt> findAllByOrderByReceiptDateDesc();
}
