package com.manacommunity.api.visitor.guestpass;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "guest_entry_scan")
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class GuestEntryScan {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "pass_id", nullable = false)
    private Long passId;
    @Column(name = "scanned_at", nullable = false)
    private LocalDateTime scannedAt;
    @Column(name = "scanned_by", length = 150)
    private String scannedBy;
    @Column(length = 60)
    private String gate;
}
