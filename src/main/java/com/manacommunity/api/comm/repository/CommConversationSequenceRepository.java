package com.manacommunity.api.comm.repository;

import com.manacommunity.api.comm.entity.CommConversationSequence;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface CommConversationSequenceRepository extends JpaRepository<CommConversationSequence, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM CommConversationSequence s WHERE s.conversationId = :conversationId")
    Optional<CommConversationSequence> findForUpdateByConversationId(@Param("conversationId") UUID conversationId);
}
