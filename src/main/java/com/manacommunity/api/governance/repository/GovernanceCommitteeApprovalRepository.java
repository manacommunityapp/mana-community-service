package com.manacommunity.api.governance.repository;

import com.manacommunity.api.governance.entity.GovernanceCommitteeApproval;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface GovernanceCommitteeApprovalRepository extends JpaRepository<GovernanceCommitteeApproval, Long> {
    List<GovernanceCommitteeApproval> findByCommunityIdOrderByCreatedAtDesc(Long communityId);
    List<GovernanceCommitteeApproval> findByCommunityIdAndStatusOrderByCreatedAtDesc(Long communityId, String status);
}
