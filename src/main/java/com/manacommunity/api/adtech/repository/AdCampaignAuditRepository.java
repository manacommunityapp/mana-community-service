package com.manacommunity.api.adtech.repository;

import com.manacommunity.api.adtech.entity.AdCampaignAuditEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface AdCampaignAuditRepository extends JpaRepository<AdCampaignAuditEntity, Long> {
    List<AdCampaignAuditEntity> findByCampaignIdOrderByOccurredAtDesc(UUID campaignId);
}
