package com.manacommunity.api.polling.repository;

import com.manacommunity.api.polling.entity.PollSecretVoterRoll;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface PollSecretVoterRollRepository extends JpaRepository<PollSecretVoterRoll, Long> {
    boolean existsByPollIdAndVoterUserId(Long pollId, Long voterUserId);
    boolean existsByPollIdAndFlatId(Long pollId, Long flatId);
    long countByPollId(Long pollId);
}
