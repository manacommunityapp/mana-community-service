package com.manacommunity.api.fresh.substitution.repository;

import com.manacommunity.api.fresh.substitution.model.FreshSubstitutionRule;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface FreshSubstitutionRuleRepository extends JpaRepository<FreshSubstitutionRule, Long> {

    /** Community-specific rules first (communityId non-null), then platform-wide (communityId null). */
    List<FreshSubstitutionRule> findByOriginalProductIdAndIsActiveTrueOrderByPriorityAsc(
            Long originalProductId);

    List<FreshSubstitutionRule> findByOriginalProductIdAndCommunityIdAndIsActiveTrueOrderByPriorityAsc(
            Long originalProductId, Long communityId);

    List<FreshSubstitutionRule> findByOriginalProductIdAndCommunityIdIsNullAndIsActiveTrueOrderByPriorityAsc(
            Long originalProductId);
}
