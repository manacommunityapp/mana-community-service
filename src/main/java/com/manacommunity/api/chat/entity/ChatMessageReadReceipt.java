package com.manacommunity.api.chat.entity;
import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;
@Entity
@Table(name = "chat_message_read_receipt",
    uniqueConstraints = @UniqueConstraint(name = "uk_read_receipt", columnNames = {"message_id", "user_id"}))
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class ChatMessageReadReceipt {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable = false) private Long messageId;
    @Column(nullable = false) private Long userId;
    @Builder.Default private LocalDateTime readAt = LocalDateTime.now();
}
