package com.manacommunity.api.chat.entity;
import com.manacommunity.api.chat.enums.ConversationType;
import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;
@Entity
@Table(name = "chat_conversation")
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class Conversation {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable = false) private Long communityId;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20) private ConversationType type;
    @Column(length = 200) private String name;
    private Long linkedEntityId;
    @Builder.Default private Boolean isActive = true;
    @Builder.Default private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime lastMessageAt;
}
