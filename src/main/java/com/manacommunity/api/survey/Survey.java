package com.manacommunity.api.survey;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** A set of questions put to residents, all of them or one tower. */
@Entity
@Table(name = "survey")
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class Survey {

    public enum Status { OPEN, CLOSED }

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @Column(nullable = false, length = 200)
    private String title;

    @Column(length = 1000)
    private String description;

    /** When true, answers are stored without the respondent's identity. */
    @Column(nullable = false)
    private boolean anonymous;

    /** Null means every resident of the society. */
    @Column(length = 50)
    private String tower;

    @Column(name = "closes_on")
    private LocalDate closesOn;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Status status;

    @Column(name = "created_by", length = 150)
    private String createdBy;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Version
    @Column(nullable = false)
    private Long version;
}
