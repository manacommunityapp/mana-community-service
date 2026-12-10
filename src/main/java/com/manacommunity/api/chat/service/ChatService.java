package com.manacommunity.api.chat.service;
import com.manacommunity.api.chat.entity.ChatMessage;
import com.manacommunity.api.chat.entity.ChatMessageReadReceipt;
import com.manacommunity.api.chat.entity.Conversation;
import com.manacommunity.api.chat.enums.MessageType;
import com.manacommunity.api.chat.repository.ChatMessageReadReceiptRepository;
import com.manacommunity.api.chat.repository.ChatMessageRepository;
import com.manacommunity.api.chat.repository.ConversationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;
import java.util.List;
@Service
@RequiredArgsConstructor
public class ChatService {
    private final ChatMessageRepository messageRepository;
    private final ChatMessageReadReceiptRepository receiptRepository;
    private final ConversationRepository conversationRepository;
    private final SimpMessagingTemplate messagingTemplate;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.platform.websocket.ClusterStompRedisPublisher stompRedisPublisher;
    @Transactional
    public ChatMessage sendMessage(Long conversationId, Long senderId, MessageType type, String content, Long replyToId) {
        ChatMessage msg = new ChatMessage();
        msg.setConversationId(conversationId);
        msg.setSenderId(senderId);
        msg.setMessageType(type);
        msg.setContent(content);
        msg.setReplyToMessageId(replyToId);
        msg = messageRepository.save(msg);
        conversationRepository.findById(conversationId).ifPresent(c -> {
            c.setLastMessageAt(LocalDateTime.now());
            conversationRepository.save(c);
        });
        String dest = "/topic/conversation/" + conversationId;
        if (stompRedisPublisher != null) {
            stompRedisPublisher.publishTopic(dest, msg);
        } else {
            messagingTemplate.convertAndSend(dest, msg);
        }
        return msg;
    }
    @Transactional
    public void markRead(Long messageId, Long userId) {
        if (!receiptRepository.existsByMessageIdAndUserId(messageId, userId)) {
            ChatMessageReadReceipt receipt = new ChatMessageReadReceipt();
            receipt.setMessageId(messageId);
            receipt.setUserId(userId);
            receiptRepository.save(receipt);
            ReadReceiptEvent receiptEvent = new ReadReceiptEvent(messageId, userId);
            if (stompRedisPublisher != null) {
                stompRedisPublisher.publishToUser(userId.toString(), "/queue/read-receipts", receiptEvent);
            } else {
                messagingTemplate.convertAndSendToUser(userId.toString(), "/queue/read-receipts", receiptEvent);
            }
        }
    }
    @Transactional
    public void deleteMessage(Long messageId, Long requesterId) {
        messageRepository.findById(messageId).ifPresent(m -> {
            if (m.getSenderId().equals(requesterId)) {
                m.setIsDeleted(true);
                messageRepository.save(m);
            }
        });
    }
    @Transactional
    public void editMessage(Long messageId, Long requesterId, String newContent) {
        messageRepository.findById(messageId).ifPresent(m -> {
            if (m.getSenderId().equals(requesterId)) {
                m.setContent(newContent);
                m.setIsEdited(true);
                m.setEditedAt(LocalDateTime.now());
                messageRepository.save(m);
                String editDest = "/topic/conversation/" + m.getConversationId() + "/edits";
                if (stompRedisPublisher != null) {
                    stompRedisPublisher.publishTopic(editDest, m);
                } else {
                    messagingTemplate.convertAndSend(editDest, m);
                }
            }
        });
    }
    public Page<ChatMessage> getMessages(Long conversationId, int page, int size) {
        return messageRepository.findByConversationIdAndIsDeletedFalseOrderByTimestampDesc(conversationId, PageRequest.of(page, size));
    }
    public List<ChatMessage> syncSince(Long conversationId, LocalDateTime since) {
        return messageRepository.findByConversationIdAndTimestampAfterAndIsDeletedFalse(conversationId, since);
    }
    public record ReadReceiptEvent(Long messageId, Long userId) {}
}
