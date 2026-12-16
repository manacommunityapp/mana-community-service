package com.manacommunity.api.comm.repository;

import com.manacommunity.api.comm.entity.CommAnnouncementAck;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CommAnnouncementAckRepository extends JpaRepository<CommAnnouncementAck, UUID> {

    Optional<CommAnnouncementAck> findByConversationIdAndUserId(UUID conversationId, Long userId);

    List<CommAnnouncementAck> findByUserId(Long userId);

    long countByConversationId(UUID conversationId);
}
