package com.manacommunity.api.staff.repository;

import com.manacommunity.api.staff.entity.ShiftDefinition;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface ShiftDefinitionRepository extends JpaRepository<ShiftDefinition, Long> {
    List<ShiftDefinition> findByCommunityIdAndIsActiveTrue(Long communityId);
    List<ShiftDefinition> findByIsActiveTrue();
}
