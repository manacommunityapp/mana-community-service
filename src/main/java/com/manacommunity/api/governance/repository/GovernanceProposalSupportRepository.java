package com.manacommunity.api.governance.repository;

import com.manacommunity.api.governance.entity.GovernanceProposalSupport;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;

@Repository
public interface GovernanceProposalSupportRepository extends JpaRepository<GovernanceProposalSupport, Long> {
    boolean existsByProposalIdAndUserId(Long proposalId, Long userId);
    List<GovernanceProposalSupport> findByUserIdAndProposalIdIn(Long userId, Collection<Long> proposalIds);
}
