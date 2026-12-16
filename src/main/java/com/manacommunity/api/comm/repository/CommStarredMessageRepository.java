package com.manacommunity.api.comm.repository;

import com.manacommunity.api.comm.entity.CommStarredMessage;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CommStarredMessageRepository extends JpaRepository<CommStarredMessage, UUID> {

    Optional<CommStarredMessage> findByUserIdAndMessageId(Long userId, UUID messageId);

    List<CommStarredMessage> findByUserIdOrderByCreatedAtDesc(Long userId);

    List<CommStarredMessage> findByUserIdAndMessageIdIn(Long userId, List<UUID> messageIds);
}
