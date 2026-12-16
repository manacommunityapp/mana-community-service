package com.manacommunity.api.comm.repository;

import com.manacommunity.api.comm.entity.CommMessageMention;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface CommMessageMentionRepository extends JpaRepository<CommMessageMention, UUID> {

    List<CommMessageMention> findByMessageId(UUID messageId);

    List<CommMessageMention> findByMentionedUserIdOrderByCreatedAtDesc(Long mentionedUserId);
}
