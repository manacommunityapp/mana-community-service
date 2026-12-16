package com.manacommunity.api.comm.repository;

import com.manacommunity.api.comm.entity.CommGroupInvitation;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CommGroupInvitationRepository extends JpaRepository<CommGroupInvitation, UUID> {

    Optional<CommGroupInvitation> findByTokenHash(String tokenHash);

    List<CommGroupInvitation> findByConversationIdOrderByCreatedAtDesc(UUID conversationId);
}
