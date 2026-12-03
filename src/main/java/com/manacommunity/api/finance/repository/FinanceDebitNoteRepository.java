package com.manacommunity.api.finance.repository;

import com.manacommunity.api.finance.entity.FinanceDebitNote;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface FinanceDebitNoteRepository extends JpaRepository<FinanceDebitNote, Long> {
    List<FinanceDebitNote> findByCommunityIdOrderByDocDateDesc(Long communityId);
    List<FinanceDebitNote> findByCommunityIdAndStatusOrderByDocDateDesc(Long communityId, String status);
    Optional<FinanceDebitNote> findByIdAndCommunityId(Long id, Long communityId);
    boolean existsByIdAndCommunityId(Long id, Long communityId);
    List<FinanceDebitNote> findAllByOrderByDocDateDesc();
    List<FinanceDebitNote> findByStatusOrderByDocDateDesc(String status);
}
