package com.manacommunity.api.chat.repository;
import com.manacommunity.api.chat.entity.ChatMessageReadReceipt;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
public interface ChatMessageReadReceiptRepository extends JpaRepository<ChatMessageReadReceipt, Long> {
    List<ChatMessageReadReceipt> findByMessageId(Long messageId);
    boolean existsByMessageIdAndUserId(Long messageId, Long userId);
}
