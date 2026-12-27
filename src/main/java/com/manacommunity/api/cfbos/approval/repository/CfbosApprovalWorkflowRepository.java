package com.manacommunity.api.cfbos.approval.repository;

import com.manacommunity.api.cfbos.approval.entity.CfbosApprovalWorkflow;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import java.util.List;
import java.util.Optional;

@Repository
public interface CfbosApprovalWorkflowRepository extends JpaRepository<CfbosApprovalWorkflow, Long> {
    Optional<CfbosApprovalWorkflow> findFirstByEntityTypeAndCommunityIdAndIsActiveTrueOrderByIdDesc(String entityType, Long communityId);

    Optional<CfbosApprovalWorkflow> findFirstByEntityTypeAndCommunityIdIsNullAndIsActiveTrueOrderByIdDesc(String entityType);

    List<CfbosApprovalWorkflow> findByEntityTypeAndCommunityIdAndIsActiveTrue(String entityType, Long communityId);

    Optional<CfbosApprovalWorkflow> findByName(String name);
}
