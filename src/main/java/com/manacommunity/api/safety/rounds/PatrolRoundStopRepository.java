package com.manacommunity.api.safety.rounds;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PatrolRoundStopRepository extends JpaRepository<PatrolRoundStop, Long> {
    List<PatrolRoundStop> findByRoundIdOrderByLoggedAtAsc(Long roundId);
}
