package com.manacommunity.api.finance.office;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface CashCountRepository extends JpaRepository<CashCount, Long> {

    List<CashCount> findTop30ByCommunityIdOrderByCountedAtDesc(Long communityId);
}
