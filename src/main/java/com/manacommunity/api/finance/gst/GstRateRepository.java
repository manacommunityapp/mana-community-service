package com.manacommunity.api.finance.gst;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface GstRateRepository extends JpaRepository<GstRate, Long> {
    List<GstRate> findByCommunityIdOrderByEffectiveFromDesc(Long communityId);

    Optional<GstRate> findByCommunityIdAndEffectiveFrom(Long communityId, LocalDate effectiveFrom);

    Optional<GstRate> findFirstByCommunityIdAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(Long communityId, LocalDate date);
}
