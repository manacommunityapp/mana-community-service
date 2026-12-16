package com.manacommunity.api.comm.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "comm_user_preference")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CommUserPreference {

    @Id
    @Column(name = "user_id")
    private Long userId;

    @Column(name = "show_online_status", nullable = false)
    @Builder.Default
    private Boolean showOnlineStatus = true;

    @Column(name = "show_last_seen", nullable = false)
    @Builder.Default
    private Boolean showLastSeen = true;

    @Column(name = "send_read_receipts", nullable = false)
    @Builder.Default
    private Boolean sendReadReceipts = true;

    @Column(name = "media_auto_download", nullable = false)
    @Builder.Default
    private Boolean mediaAutoDownload = true;

    @Column(name = "enter_to_send", nullable = false)
    @Builder.Default
    private Boolean enterToSend = true;

    @Column(name = "quiet_hours_enabled", nullable = false)
    @Builder.Default
    private Boolean quietHoursEnabled = false;

    @Column(name = "quiet_start", length = 8)
    private String quietStart;

    @Column(name = "quiet_end", length = 8)
    private String quietEnd;

    @Column(name = "allow_non_contact_dm", nullable = false)
    @Builder.Default
    private Boolean allowNonContactDm = true;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    @PreUpdate
    protected void touch() {
        updatedAt = LocalDateTime.now();
    }
}
