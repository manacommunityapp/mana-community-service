package com.manacommunity.api.repository;

import com.manacommunity.api.model.CposCrmSiteVisit;
import org.springframework.data.jpa.repository.JpaRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface CposCrmSiteVisitRepository extends JpaRepository<CposCrmSiteVisit, Long> {
    List<CposCrmSiteVisit> findByCommunityIdOrderByScheduledAtAsc(Long communityId);
    Optional<CposCrmSiteVisit> findByIdAndCommunityId(Long id, Long communityId);
    List<CposCrmSiteVisit> findByCommunityIdAndStatusAndScheduledAtBetween(
            Long communityId, String status, LocalDateTime from, LocalDateTime to);
}
