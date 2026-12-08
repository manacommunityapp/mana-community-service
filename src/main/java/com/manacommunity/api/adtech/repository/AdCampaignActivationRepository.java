package com.manacommunity.api.adtech.repository;

import com.manacommunity.api.adtech.entity.AdCampaignActivationEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AdCampaignActivationRepository extends JpaRepository<AdCampaignActivationEntity, Long> {
    List<AdCampaignActivationEntity> findByCampaignIdOrderByStartsAtAsc(UUID campaignId);
    Optional<AdCampaignActivationEntity> findByActivationId(UUID activationId);
}
