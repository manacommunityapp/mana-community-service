package com.manacommunity.api.hrm.repository;

import com.manacommunity.api.hrm.entity.HrContractorPunch;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;

public interface HrContractorPunchRepository extends JpaRepository<HrContractorPunch, Long> {
    List<HrContractorPunch> findByCommunityIdAndPunchedAtBetweenOrderByPunchedAtAscIdAsc(
            Long communityId, LocalDateTime from, LocalDateTime to);
}
