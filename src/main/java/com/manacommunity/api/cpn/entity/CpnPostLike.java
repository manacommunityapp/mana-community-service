package com.manacommunity.api.cpn.entity;

import jakarta.persistence.*;
import lombok.*;

import java.io.Serializable;
import java.time.LocalDateTime;

@Entity
@Table(name = "cpn_post_like")
@IdClass(CpnPostLike.Key.class)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class CpnPostLike {
    @Id
    @Column(name = "post_id")
    private Long postId;

    @Id
    @Column(name = "user_id")
    private Long userId;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    public CpnPostLike(Long postId, Long userId) {
        this.postId = postId;
        this.userId = userId;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Key implements Serializable {
        private Long postId;
        private Long userId;
    }
}
