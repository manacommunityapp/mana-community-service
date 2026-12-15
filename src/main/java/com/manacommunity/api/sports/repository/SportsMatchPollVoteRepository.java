package com.manacommunity.api.sports.repository;

import com.manacommunity.api.sports.model.SportsMatchPollVote;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface SportsMatchPollVoteRepository extends JpaRepository<SportsMatchPollVote, Long> {
    List<SportsMatchPollVote> findByMatchId(Long matchId);
    List<SportsMatchPollVote> findByMatchIdIn(Collection<Long> matchIds);
    Optional<SportsMatchPollVote> findByMatchIdAndUserId(Long matchId, Long userId);
}
