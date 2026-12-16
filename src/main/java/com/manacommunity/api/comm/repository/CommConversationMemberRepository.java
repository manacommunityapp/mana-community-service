package com.manacommunity.api.comm.repository;

import com.manacommunity.api.comm.entity.CommConversationMember;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CommConversationMemberRepository extends JpaRepository<CommConversationMember, UUID> {

    Optional<CommConversationMember> findByConversationIdAndUserId(UUID conversationId, Long userId);

    List<CommConversationMember> findByConversationIdAndIsActiveTrue(UUID conversationId);

    List<CommConversationMember> findByUserIdAndIsActiveTrue(Long userId);

    @Query("""
            SELECT m FROM CommConversationMember m
            JOIN CommConversation c ON c.id = m.conversationId
            WHERE m.userId = :userId
              AND m.isActive = true
              AND c.isActive = true
            ORDER BY m.isPinned DESC, COALESCE(c.lastMessageAt, c.createdAt) DESC
            """)
    List<CommConversationMember> findActiveMembershipsOrdered(@Param("userId") Long userId);

    long countByConversationIdAndIsActiveTrue(UUID conversationId);

    @Query("""
            SELECT COUNT(DISTINCT m.userId) FROM CommConversationMember m
            JOIN CommConversation c ON c.id = m.conversationId
            WHERE m.isActive = true
              AND c.isActive = true
              AND (:communityId IS NULL OR c.communityId = :communityId)
            """)
    long countDistinctActiveUsersByCommunity(@Param("communityId") Long communityId);

    @Query("""
            SELECT m FROM CommConversationMember m
            JOIN CommConversation c ON c.id = m.conversationId
            WHERE m.approvalStatus = 'PENDING'
              AND c.isActive = true
              AND (:communityId IS NULL OR c.communityId = :communityId)
            ORDER BY m.joinedAt DESC
            """)
    List<CommConversationMember> findPendingMemberApprovals(@Param("communityId") Long communityId);
}
