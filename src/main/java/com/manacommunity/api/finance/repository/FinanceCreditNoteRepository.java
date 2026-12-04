package com.manacommunity.api.finance.repository;

import com.manacommunity.api.finance.entity.FinanceCreditNote;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface FinanceCreditNoteRepository extends JpaRepository<FinanceCreditNote, Long> {
    List<FinanceCreditNote> findByCommunityIdOrderByDocDateDesc(Long communityId);
    List<FinanceCreditNote> findByCommunityIdAndStatusOrderByDocDateDesc(Long communityId, String status);
    Optional<FinanceCreditNote> findByIdAndCommunityId(Long id, Long communityId);
    boolean existsByIdAndCommunityId(Long id, Long communityId);
    List<FinanceCreditNote> findAllByOrderByDocDateDesc();
    List<FinanceCreditNote> findByStatusOrderByDocDateDesc(String status);
}
