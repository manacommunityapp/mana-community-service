package com.manacommunity.api.chat.repository;
import com.manacommunity.api.chat.entity.Conversation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
public interface ConversationRepository extends JpaRepository<Conversation, Long> {
    List<Conversation> findByCommunityIdAndIsActiveTrue(Long communityId);
    @Query("SELECT c FROM Conversation c JOIN ConversationMember m ON m.conversationId = c.id WHERE m.userId = :uid AND m.isActive = true ORDER BY c.lastMessageAt DESC")
    List<Conversation> findByMemberUserId(@Param("uid") Long userId);
}
