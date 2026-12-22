package com.manacommunity.api.events.leads;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "event_sponsor_stall_code")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class EventSponsorStallCode {
    @Id
    @Column(name = "sponsor_id")
    private Long sponsorId;

    @Column(nullable = false, unique = true, length = 40)
    private String code;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();
}
