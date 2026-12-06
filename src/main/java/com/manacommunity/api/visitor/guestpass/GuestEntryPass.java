package com.manacommunity.api.visitor.guestpass;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/** A pass a guest can present at the gate a limited number of times within a period. */
@Entity
@Table(name = "guest_entry_pass")
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class GuestEntryPass {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "community_id", nullable = false)
    private Long communityId;
    @Column(name = "resident_id", nullable = false)
    private Long residentId;
    @Column(name = "resident_name", length = 150)
    private String residentName;
    @Column(name = "flat_number", length = 40)
    private String flatNumber;
    @Column(name = "guest_name", nullable = false, length = 150)
    private String guestName;
    @Column(name = "guest_phone", length = 30)
    private String guestPhone;
    @Column(name = "valid_from", nullable = false)
    private LocalDateTime validFrom;
    @Column(name = "valid_until", nullable = false)
    private LocalDateTime validUntil;
    @Column(name = "max_entries", nullable = false)
    private int maxEntries;
    @Column(name = "used_entries", nullable = false)
    private int usedEntries;
    @Column(length = 300)
    private String purpose;
    @Column(name = "pass_code", nullable = false, unique = true, length = 20)
    private String passCode;
    @Column(nullable = false, length = 20)
    private String status;

    /** A recurring invite is entered with a code that changes every day, not with its pass code. */
    @Column(nullable = false)
    private boolean recurring;

    @Column(name = "daily_seed", length = 64)
    private String dailySeed;
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;
    @Version
    private Long version;
}
