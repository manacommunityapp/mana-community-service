package com.manacommunity.api.finance.discount;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ScheduledDiscountRepository extends JpaRepository<ScheduledDiscount, Long> {
    List<ScheduledDiscount> findByCommunityIdOrderByBillingMonthDescIdDesc(Long communityId);

    List<ScheduledDiscount> findByCommunityIdAndBillingMonthAndCancelledFalse(Long communityId, String billingMonth);
}
