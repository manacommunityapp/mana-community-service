package com.manacommunity.api.chat.repository;
import com.manacommunity.api.chat.entity.ChatMessage;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import java.time.LocalDateTime;
import java.util.List;
public interface ChatMessageRepository extends JpaRepository<ChatMessage, Long> {
    Page<ChatMessage> findByConversationIdAndIsDeletedFalseOrderByTimestampDesc(Long conversationId, Pageable pageable);
    List<ChatMessage> findByConversationIdAndTimestampAfterAndIsDeletedFalse(Long conversationId, LocalDateTime since);
}
