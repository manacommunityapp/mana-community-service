package com.manacommunity.api.adtech.repository;

import com.manacommunity.api.adtech.entity.AdClickEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface AdClickRepository extends JpaRepository<AdClickEntity, Long> {
    List<AdClickEntity> findByCampaignId(UUID campaignId);
}
