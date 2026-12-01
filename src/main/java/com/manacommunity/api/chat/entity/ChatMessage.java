package com.manacommunity.api.chat.entity;
import com.manacommunity.api.chat.enums.MessageType;
import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;
@Entity
@Table(name = "chat_message")
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class ChatMessage {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable = false) private Long conversationId;
    @Column(nullable = false) private Long senderId;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20) private MessageType messageType;
    @Column(columnDefinition = "TEXT") private String content;
    @Column(columnDefinition = "TEXT") private String attachmentsJson;
    private Long replyToMessageId;
    @Builder.Default private Boolean isEdited = false;
    @Builder.Default private Boolean isDeleted = false;
    @Builder.Default private LocalDateTime timestamp = LocalDateTime.now();
    private LocalDateTime editedAt;
}
