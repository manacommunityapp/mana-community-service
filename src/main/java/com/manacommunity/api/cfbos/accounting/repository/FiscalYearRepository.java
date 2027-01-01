package com.manacommunity.api.cfbos.accounting.repository;

import com.manacommunity.api.cfbos.accounting.entity.FiscalYear;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface FiscalYearRepository extends JpaRepository<FiscalYear, Long> {
    /** The year shared by every society, from before each had its own. Never another society's. */
    Optional<FiscalYear> findByIsCurrentTrueAndCommunityIdIsNull();
    List<FiscalYear> findByCommunityIdOrderByStartDateDesc(Long communityId);
    Optional<FiscalYear> findByIsCurrentTrueAndCommunityId(Long communityId);
    Optional<FiscalYear> findByName(String name);
    Optional<FiscalYear> findByCommunityIdAndName(Long communityId, String name);
}
