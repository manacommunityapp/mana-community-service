package com.manacommunity.api.cpn.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "cpn_post")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CpnPost {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @Column(name = "author_user_id", nullable = false)
    private Long authorUserId;

    @Column(name = "author_name", nullable = false, length = 150)
    private String authorName;

    @Column(name = "author_headline", length = 200)
    private String authorHeadline;

    @Column(name = "author_flat", length = 60)
    private String authorFlat;

    @Column(name = "post_type", nullable = false, length = 20)
    private String postType;

    @Column(nullable = false, length = 2000)
    private String content;

    @Column(length = 300)
    private String hashtags;

    @Column(nullable = false)
    @Builder.Default
    private boolean deleted = false;

    @Column(name = "created_at", nullable = false)
    @Builder.Default
    private LocalDateTime createdAt = LocalDateTime.now();
}
