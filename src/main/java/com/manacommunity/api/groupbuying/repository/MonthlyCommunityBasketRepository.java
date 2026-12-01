package com.manacommunity.api.groupbuying.repository;

import com.manacommunity.api.groupbuying.model.MonthlyCommunityBasket;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface MonthlyCommunityBasketRepository extends JpaRepository<MonthlyCommunityBasket, Long> {
    List<MonthlyCommunityBasket> findByCommunityIdOrderByCreatedAtDesc(Long communityId);
}
