package com.manacommunity.api.governance.repository;

import com.manacommunity.api.governance.entity.GovernanceCommitteeSignoff;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface GovernanceCommitteeSignoffRepository extends JpaRepository<GovernanceCommitteeSignoff, Long> {
    boolean existsByApprovalIdAndMemberUserId(Long approvalId, Long memberUserId);
    List<GovernanceCommitteeSignoff> findByApprovalIdOrderBySignedAtAsc(Long approvalId);
}
