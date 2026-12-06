package com.manacommunity.api.helpdesk.entity;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "helpdesk_category")
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class HelpdeskCategory {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "community_id", nullable = false)
    private Long communityId;
    @Column(nullable = false, length = 80)
    private String name;
    /** The built-in category used for SLA rules, assignment and escalation. */
    @Enumerated(EnumType.STRING)
    @Column(name = "base_category", nullable = false, length = 30)
    private Ticket.TicketCategory baseCategory;
    @Column(length = 80)
    private String department;
    @Column(nullable = false)
    private boolean active;
}
