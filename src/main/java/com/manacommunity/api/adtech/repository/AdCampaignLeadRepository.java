package com.manacommunity.api.adtech.repository;

import com.manacommunity.api.adtech.entity.AdCampaignLeadEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AdCampaignLeadRepository extends JpaRepository<AdCampaignLeadEntity, Long> {
    List<AdCampaignLeadEntity> findByCampaignIdOrderByCreatedAtDesc(UUID campaignId);
    Optional<AdCampaignLeadEntity> findByLeadId(UUID leadId);
}
