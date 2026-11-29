package com.manacommunity.api.helpdesk.repository;

import com.manacommunity.api.helpdesk.entity.ChecklistTemplate;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ChecklistTemplateRepository extends JpaRepository<ChecklistTemplate, Long> {

    List<ChecklistTemplate> findByCommunityIdAndIsActiveTrue(Long communityId);

    List<ChecklistTemplate> findByCommunityIdAndAssetId(Long communityId, Long assetId);
}
