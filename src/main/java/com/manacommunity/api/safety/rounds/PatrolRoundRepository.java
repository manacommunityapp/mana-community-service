package com.manacommunity.api.safety.rounds;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface PatrolRoundRepository extends JpaRepository<PatrolRound, Long> {
    List<PatrolRound> findTop100ByCommunityIdOrderByStartTimeDesc(Long communityId);

    List<PatrolRound> findByCommunityIdAndStartTimeBetweenOrderByStartTimeDesc(Long communityId,
                                                                             LocalDateTime from, LocalDateTime to);

    Optional<PatrolRound> findFirstByGuardIdAndStatusOrderByStartTimeDesc(Long guardId, String status);
}
