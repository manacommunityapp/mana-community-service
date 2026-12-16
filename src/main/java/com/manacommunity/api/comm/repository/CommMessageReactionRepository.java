package com.manacommunity.api.comm.repository;

import com.manacommunity.api.comm.entity.CommMessageReaction;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CommMessageReactionRepository extends JpaRepository<CommMessageReaction, UUID> {

    Optional<CommMessageReaction> findByMessageIdAndUserIdAndEmoji(UUID messageId, Long userId, String emoji);

    List<CommMessageReaction> findByMessageId(UUID messageId);

    List<CommMessageReaction> findByMessageIdIn(List<UUID> messageIds);
}
