package com.manacommunity.api.finance.office;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface RecurringBillingPlanRepository extends JpaRepository<RecurringBillingPlan, Long> {

    List<RecurringBillingPlan> findByCommunityIdOrderByIdAsc(Long communityId);

    List<RecurringBillingPlan> findByActiveTrue();
}
