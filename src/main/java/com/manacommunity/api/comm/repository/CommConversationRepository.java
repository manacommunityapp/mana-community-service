package com.manacommunity.api.comm.repository;

import com.manacommunity.api.comm.entity.CommConversation;
import com.manacommunity.api.comm.enums.CommConversationType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CommConversationRepository extends JpaRepository<CommConversation, UUID> {

    Optional<CommConversation> findByLegacyId(Long legacyId);

    Optional<CommConversation> findFirstByContextTypeAndContextIdAndIsActiveTrue(String contextType, String contextId);

    List<CommConversation> findByCommunityIdAndTypeAndIsActiveTrueOrderByLastMessageAtDesc(Long communityId, CommConversationType type);

    List<CommConversation> findByCommunityIdAndIsActiveTrueOrderByLastMessageAtDesc(Long communityId);

    @Query("""
            SELECT m.conversationId FROM CommConversationMember m
            JOIN CommConversation c ON c.id = m.conversationId
            WHERE c.type = com.manacommunity.api.comm.enums.CommConversationType.DIRECT
              AND c.isActive = true
              AND m.isActive = true
              AND m.userId IN (:userA, :userB)
            GROUP BY m.conversationId
            HAVING COUNT(DISTINCT m.userId) = 2
            """)
    List<UUID> findDirectConversationIds(@Param("userA") Long userA, @Param("userB") Long userB);

    @Query("""
            SELECT c FROM CommConversation c
            WHERE c.isActive = true
              AND c.type = :type
              AND LOWER(TRIM(COALESCE(c.title, ''))) = LOWER(TRIM(:title))
              AND ((:communityId IS NULL AND c.communityId IS NULL) OR c.communityId = :communityId)
            ORDER BY c.createdAt ASC
            """)
    List<CommConversation> findByTypeAndTitleAndCommunity(
            @Param("type") CommConversationType type,
            @Param("title") String title,
            @Param("communityId") Long communityId);

    @Query("""
            SELECT c FROM CommConversation c
            WHERE c.isActive = true
              AND c.type = com.manacommunity.api.comm.enums.CommConversationType.SAVED_NOTES
              AND c.createdBy = :userId
            """)
    Optional<CommConversation> findSavedNotesConversation(@Param("userId") Long userId);

    long countByCommunityIdAndIsActiveTrue(Long communityId);

    @Query("""
            SELECT c FROM CommConversation c
            WHERE c.type NOT IN (com.manacommunity.api.comm.enums.CommConversationType.DIRECT, com.manacommunity.api.comm.enums.CommConversationType.SAVED_NOTES)
              AND (:communityId IS NULL OR c.communityId = :communityId)
            ORDER BY COALESCE(c.lastMessageAt, c.createdAt) DESC
            """)
    List<CommConversation> findAllGroupsAndChannelsForAdmin(@Param("communityId") Long communityId);

    @Query("""
            SELECT c FROM CommConversation c
            WHERE c.isActive = true
              AND c.approvalStatus = 'APPROVED'
              AND COALESCE(c.visibility, 'COMMUNITY_PUBLIC') <> 'INVITE_ONLY'
              AND c.type IN (
                  com.manacommunity.api.comm.enums.CommConversationType.GROUP,
                  com.manacommunity.api.comm.enums.CommConversationType.COMMUNITY,
                  com.manacommunity.api.comm.enums.CommConversationType.SCHOOL_GROUP,
                  com.manacommunity.api.comm.enums.CommConversationType.SPORTS_GROUP,
                  com.manacommunity.api.comm.enums.CommConversationType.EVENT_GROUP,
                  com.manacommunity.api.comm.enums.CommConversationType.INTER_COMMUNITY
              )
              AND (:communityId IS NULL OR c.communityId = :communityId OR c.scope = com.manacommunity.api.comm.enums.CommConversationScope.INTER_COMMUNITY)
            ORDER BY COALESCE(c.lastMessageAt, c.createdAt) DESC
            """)
    List<CommConversation> findDiscoverableGroups(@Param("communityId") Long communityId);
}
