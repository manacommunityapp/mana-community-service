package com.manacommunity.api.sports.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * A custom milestone attached to a {@link SportsTournament}, shown in the
 * "SportsTournament Timeline" section of the announcement email. When no custom
 * entries exist the service falls back to milestones derived from the
 * tournament's own registration/event dates.
 */
@Entity
@Table(name = "sports_tournament_timeline_entry")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SportsTournamentTimelineEntry {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tournament_id", nullable = false)
    // Not part of the answer: the caller named the tournament, and it is not loaded when the answer is written
    @JsonIgnore
    private SportsTournament tournament;

    /** Concrete date of the milestone; formatted for display when present. */
    @Column(name = "entry_date")
    private LocalDate entryDate;

    /** Optional display label used when there is no concrete date (e.g. "Opening Day"). */
    @Column(name = "date_label", length = 60)
    private String dateLabel;

    @Column(length = 150, nullable = false)
    private String title;

    @Column(length = 500)
    private String description;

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
