package com.manacommunity.api.chat.entity;
import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;
@Entity
@Table(name = "chat_conversation_member",
    uniqueConstraints = @UniqueConstraint(name = "uk_conv_member", columnNames = {"conversation_id", "user_id"}))
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class ConversationMember {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable = false) private Long conversationId;
    @Column(nullable = false) private Long userId;
    @Column(length = 20) @Builder.Default private String role = "MEMBER";
    @Builder.Default private LocalDateTime joinedAt = LocalDateTime.now();
    @Builder.Default private Boolean isActive = true;
    private Long lastReadMessageId;
}
