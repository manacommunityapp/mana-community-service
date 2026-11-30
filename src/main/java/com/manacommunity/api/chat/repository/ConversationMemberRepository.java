package com.manacommunity.api.chat.repository;
import com.manacommunity.api.chat.entity.ConversationMember;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
public interface ConversationMemberRepository extends JpaRepository<ConversationMember, Long> {
    List<ConversationMember> findByConversationIdAndIsActiveTrue(Long conversationId);
    Optional<ConversationMember> findByConversationIdAndUserId(Long conversationId, Long userId);
    boolean existsByConversationIdAndUserIdAndIsActiveTrue(Long conversationId, Long userId);
}
