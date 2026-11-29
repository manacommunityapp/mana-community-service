package com.manacommunity.api.chat.controller;
import com.manacommunity.api.chat.entity.ChatMessage;
import com.manacommunity.api.chat.entity.Conversation;
import com.manacommunity.api.chat.service.ChatService;
import com.manacommunity.api.chat.service.ConversationService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDateTime;
import java.util.List;
@RestController
@RequestMapping("/api/chat")
@RequiredArgsConstructor
public class ChatRestController {
    private final ChatService chatService;
    private final ConversationService conversationService;
    @GetMapping("/conversations")
    public ResponseEntity<List<Conversation>> getConversations(@RequestParam Long userId) {
        return ResponseEntity.ok(conversationService.getUserConversations(userId));
    }
    @GetMapping("/conversations/{conversationId}/messages")
    public ResponseEntity<Page<ChatMessage>> getMessages(@PathVariable Long conversationId,
                                                          @RequestParam(defaultValue = "0") int page,
                                                          @RequestParam(defaultValue = "50") int size) {
        return ResponseEntity.ok(chatService.getMessages(conversationId, page, size));
    }
    @GetMapping("/sync")
    public ResponseEntity<List<ChatMessage>> sync(@RequestParam Long conversationId,
                                                   @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime since) {
        return ResponseEntity.ok(chatService.syncSince(conversationId, since));
    }
    @DeleteMapping("/messages/{messageId}")
    public ResponseEntity<Void> deleteMessage(@PathVariable Long messageId, @RequestParam Long userId) {
        chatService.deleteMessage(messageId, userId);
        return ResponseEntity.noContent().build();
    }
}
