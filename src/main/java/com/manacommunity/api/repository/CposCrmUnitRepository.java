package com.manacommunity.api.repository;

import com.manacommunity.api.model.CposCrmUnit;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface CposCrmUnitRepository extends JpaRepository<CposCrmUnit, Long> {
    List<CposCrmUnit> findByCommunityIdOrderByProjectNameAscTowerAscFloorNumberAscUnitNumberAsc(Long communityId);
    Optional<CposCrmUnit> findByIdAndCommunityId(Long id, Long communityId);
}
