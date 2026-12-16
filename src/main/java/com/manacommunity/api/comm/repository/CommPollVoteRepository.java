package com.manacommunity.api.comm.repository;

import com.manacommunity.api.comm.entity.CommPollVote;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CommPollVoteRepository extends JpaRepository<CommPollVote, UUID> {

    List<CommPollVote> findByMessageId(UUID messageId);

    List<CommPollVote> findByMessageIdAndUserId(UUID messageId, Long userId);

    Optional<CommPollVote> findByMessageIdAndUserIdAndOptionId(UUID messageId, Long userId, String optionId);
}
