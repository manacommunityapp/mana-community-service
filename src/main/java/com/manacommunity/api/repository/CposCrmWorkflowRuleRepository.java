package com.manacommunity.api.repository;

import com.manacommunity.api.model.CposCrmWorkflowRule;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface CposCrmWorkflowRuleRepository extends JpaRepository<CposCrmWorkflowRule, Long> {
    List<CposCrmWorkflowRule> findByCommunityIdOrderByCreatedAtDesc(Long communityId);
    List<CposCrmWorkflowRule> findByCommunityIdAndTriggerEventAndActiveTrue(Long communityId, String triggerEvent);
    Optional<CposCrmWorkflowRule> findByIdAndCommunityId(Long id, Long communityId);
}
