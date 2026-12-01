package com.manacommunity.api.experiences.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "experience_waitlist")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ExperienceWaitlistEntity {

    @Id
    @Column(name = "waitlist_id", length = 64)
    private String waitlistId;

    @Column(name = "experience_id", nullable = false, length = 64)
    private String experienceId;

    @Column(name = "user_id")
    private Long userId;

    @Column(nullable = false)
    private Integer position;

    @Column(length = 120)
    private String name;

    @Column(length = 30)
    private String phone;

    @Column(name = "joined_at", length = 40)
    private String joinedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private LocalDateTime createdAt = LocalDateTime.now();
}
