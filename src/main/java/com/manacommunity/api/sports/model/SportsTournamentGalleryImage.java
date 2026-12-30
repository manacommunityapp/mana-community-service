package com.manacommunity.api.sports.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/**
 * A gallery/memory tile attached to a {@link SportsTournament}, shown in the
 * "Memories &amp; Gallery" section of the announcement email.
 */
@Entity
@Table(name = "sports_tournament_gallery_image")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SportsTournamentGalleryImage {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tournament_id", nullable = false)
    // Not part of the answer: the caller named the tournament, and it is not loaded when the answer is written
    @JsonIgnore
    private SportsTournament tournament;

    @Column(length = 100)
    private String title;

    // TEXT: may hold a URL or an inline base64 data-URI.
    @Column(name = "image_url", columnDefinition = "TEXT")
    private String imageUrl;

    @Column(name = "bg_color", length = 20)
    private String bgColor;

    @Column(length = 20)
    private String icon;

    @Column(name = "sort_order")
    @Builder.Default
    private Integer sortOrder = 0;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @PrePersist
    void onCreate() {
        createdAt = LocalDateTime.now();
    }
}
