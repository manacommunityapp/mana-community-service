package com.manacommunity.api.finance.repository;

import com.manacommunity.api.finance.entity.FinanceBusinessExpense;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface FinanceBusinessExpenseRepository extends JpaRepository<FinanceBusinessExpense, Long> {
    List<FinanceBusinessExpense> findByCommunityIdOrderByDocDateDesc(Long communityId);
    List<FinanceBusinessExpense> findByCommunityIdAndStatusOrderByDocDateDesc(Long communityId, String status);
    Optional<FinanceBusinessExpense> findByIdAndCommunityId(Long id, Long communityId);
    boolean existsByIdAndCommunityId(Long id, Long communityId);
    List<FinanceBusinessExpense> findAllByOrderByDocDateDesc();
    List<FinanceBusinessExpense> findByStatusOrderByDocDateDesc(String status);
}
