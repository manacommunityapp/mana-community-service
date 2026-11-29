package com.manacommunity.api.polling.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.OffsetDateTime;

/**
 * Tracks who has voted in an anonymous poll (and per-flat deduplication)
 * WITHOUT storing which option they chose.
 */
@Entity
@Table(
    name = "poll_secret_voter_roll",
    uniqueConstraints = @UniqueConstraint(name = "uq_poll_secret_roll_user", columnNames = {"poll_id", "voter_user_id"})
)
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class PollSecretVoterRoll {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "poll_id", nullable = false)
    private Long pollId;

    @Column(name = "voter_user_id", nullable = false)
    private Long voterUserId;

    @Column(name = "flat_id")
    private Long flatId;

    @CreationTimestamp
    @Column(name = "voted_at", updatable = false)
    private OffsetDateTime votedAt;
}
