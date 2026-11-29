package com.manacommunity.api.governance.repository;

import com.manacommunity.api.governance.entity.GovernanceResolutionVote;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface GovernanceResolutionVoteRepository extends JpaRepository<GovernanceResolutionVote, Long> {
    boolean existsByResolutionIdAndFlatId(Long resolutionId, Long flatId);
    boolean existsByResolutionIdAndVoterUserId(Long resolutionId, Long voterUserId);
    List<GovernanceResolutionVote> findByResolutionId(Long resolutionId);
}
