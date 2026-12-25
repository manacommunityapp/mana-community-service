package com.manacommunity.api.repository;

import com.manacommunity.api.model.MsmeFinanceApplication;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface MsmeFinanceApplicationRepository extends JpaRepository<MsmeFinanceApplication, Long> {
    List<MsmeFinanceApplication> findByCommunityIdOrderByCreatedAtDesc(Long communityId);
    Optional<MsmeFinanceApplication> findByIdAndCommunityId(Long id, Long communityId);
}
