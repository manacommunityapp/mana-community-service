package com.manacommunity.api.governance.repository;

import com.manacommunity.api.governance.entity.GovernanceBallotVote;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface GovernanceBallotVoteRepository extends JpaRepository<GovernanceBallotVote, Long> {
    boolean existsByBallotIdAndFlatId(Long ballotId, Long flatId);
    boolean existsByBallotIdAndVoterUserId(Long ballotId, Long voterUserId);
    List<GovernanceBallotVote> findByBallotId(Long ballotId);
}
