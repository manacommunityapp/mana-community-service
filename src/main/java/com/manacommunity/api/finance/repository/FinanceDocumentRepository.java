package com.manacommunity.api.finance.repository;

import com.manacommunity.api.finance.entity.FinanceDocument;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface FinanceDocumentRepository extends JpaRepository<FinanceDocument, Long> {
    List<FinanceDocument> findByCommunityIdAndTypeOrderByDocDateDesc(Long communityId, FinanceDocument.Type type);
    List<FinanceDocument> findByCommunityIdOrderByDocDateDesc(Long communityId);
    Optional<FinanceDocument> findByIdAndCommunityId(Long id, Long communityId);
    boolean existsByIdAndCommunityId(Long id, Long communityId);
    List<FinanceDocument> findByTypeOrderByDocDateDesc(FinanceDocument.Type type);
    List<FinanceDocument> findAllByOrderByDocDateDesc();
}
