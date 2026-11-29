package com.manacommunity.api.freshkitchen.repository;

import com.manacommunity.api.freshkitchen.model.FreshSubscriptionPause;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface FreshSubscriptionPauseRepository extends JpaRepository<FreshSubscriptionPause, Long> {
    List<FreshSubscriptionPause> findByBasketIdOrderByCreatedAtDesc(Long basketId);
    List<FreshSubscriptionPause> findByUserIdOrderByCreatedAtDesc(Long userId);
}
