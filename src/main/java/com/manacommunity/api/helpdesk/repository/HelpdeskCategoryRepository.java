package com.manacommunity.api.helpdesk.repository;

import com.manacommunity.api.helpdesk.entity.HelpdeskCategory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface HelpdeskCategoryRepository extends JpaRepository<HelpdeskCategory, Long> {
    List<HelpdeskCategory> findByCommunityIdOrderByName(Long communityId);

    Optional<HelpdeskCategory> findByIdAndCommunityId(Long id, Long communityId);

    Optional<HelpdeskCategory> findByCommunityIdAndNameIgnoreCase(Long communityId, String name);
}
