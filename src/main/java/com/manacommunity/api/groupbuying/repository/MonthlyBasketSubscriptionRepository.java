package com.manacommunity.api.groupbuying.repository;

import com.manacommunity.api.groupbuying.model.MonthlyBasketSubscription;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface MonthlyBasketSubscriptionRepository extends JpaRepository<MonthlyBasketSubscription, Long> {
    Optional<MonthlyBasketSubscription> findByBasketIdAndUserId(Long basketId, Long userId);
    List<MonthlyBasketSubscription> findByUserIdAndCommunityId(Long userId, Long communityId);
}
