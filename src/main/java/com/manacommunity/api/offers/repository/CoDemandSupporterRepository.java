package com.manacommunity.api.offers.repository;

import com.manacommunity.api.offers.entity.CoDemandSupporter;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface CoDemandSupporterRepository extends JpaRepository<CoDemandSupporter, Long> {
    List<CoDemandSupporter> findByPoolId(Long poolId);
    Optional<CoDemandSupporter> findByPoolIdAndUserId(Long poolId, Long userId);
}
