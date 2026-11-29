package com.manacommunity.api.governance.repository;

import com.manacommunity.api.governance.entity.CommunityBylawConfig;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface CommunityBylawConfigRepository extends JpaRepository<CommunityBylawConfig, Long> {
    Optional<CommunityBylawConfig> findByCommunityId(Long communityId);
}
