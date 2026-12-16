package com.manacommunity.api.comm.repository;

import com.manacommunity.api.comm.entity.CommMessage;
import com.manacommunity.api.comm.entity.CommMessageId;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CommMessageRepository extends JpaRepository<CommMessage, CommMessageId> {

    Optional<CommMessage> findFirstById(UUID id);

    Optional<CommMessage> findFirstByConversationIdAndSenderIdAndClientMessageId(
            UUID conversationId, Long senderId, UUID clientMessageId);

    @Query("""
            SELECT m FROM CommMessage m
            WHERE m.conversationId = :conversationId
              AND (:beforeSeq IS NULL OR m.seqNo < :beforeSeq)
            ORDER BY m.seqNo DESC
            """)
    List<CommMessage> findCursorBefore(
            @Param("conversationId") UUID conversationId,
            @Param("beforeSeq") Long beforeSeq,
            Pageable pageable);

    @Query("""
            SELECT m FROM CommMessage m
            WHERE m.conversationId = :conversationId
              AND m.seqNo > :afterSeq
            ORDER BY m.seqNo ASC
            """)
    List<CommMessage> findCursorAfter(
            @Param("conversationId") UUID conversationId,
            @Param("afterSeq") Long afterSeq,
            Pageable pageable);

    List<CommMessage> findByConversationIdAndIsPinnedTrueAndIsDeletedFalseOrderBySeqNoDesc(UUID conversationId);

    @Query("""
            SELECT m FROM CommMessage m
            WHERE m.conversationId IN :conversationIds
              AND m.isDeleted = false
              AND m.content IS NOT NULL
              AND LOWER(m.content) LIKE LOWER(CONCAT('%', :query, '%'))
            ORDER BY m.createdAt DESC
            """)
    List<CommMessage> searchInConversations(
            @Param("conversationIds") List<UUID> conversationIds,
            @Param("query") String query,
            Pageable pageable);

    @Query("""
            SELECT COUNT(m) FROM CommMessage m
            WHERE m.conversationId = :conversationId
              AND m.seqNo > :afterSeq
              AND m.senderId <> :userId
              AND m.isDeleted = false
            """)
    long countUnreadAfterSeq(
            @Param("conversationId") UUID conversationId,
            @Param("afterSeq") Long afterSeq,
            @Param("userId") Long userId);

    @Query(value = """
            SELECT CAST(m.created_at AS DATE) AS msg_day, COUNT(*) AS cnt
            FROM manacommunity.comm_message m
            JOIN manacommunity.comm_conversation c ON c.id = m.conversation_id
            WHERE m.is_deleted = FALSE
              AND m.created_at >= :since
              AND (:communityId IS NULL OR c.community_id = :communityId)
            GROUP BY CAST(m.created_at AS DATE)
            ORDER BY msg_day ASC
            """, nativeQuery = true)
    List<Object[]> countDailyMessagesSince(
            @Param("communityId") Long communityId,
            @Param("since") java.time.LocalDateTime since);
}
