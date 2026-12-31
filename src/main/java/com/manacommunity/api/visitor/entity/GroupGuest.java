package com.manacommunity.api.visitor.entity;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "visitor_group_guest")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class GroupGuest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "group_invite_id", nullable = false)
    @com.fasterxml.jackson.annotation.JsonIgnore
    private GroupInvite groupInvite;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(length = 15)
    private String phone;

    @Column(name = "vehicle_number", length = 20)
    private String vehicleNumber;

    @Column(name = "is_checked_in")
    @Builder.Default
    private Boolean isCheckedIn = false;

    @Column(name = "checked_in_at")
    private java.time.LocalDateTime checkedInAt;

    @Column(name = "checked_in_by", length = 100)
    private String checkedInBy;

    /** Photo taken by the guard at entry. Kept out of the host's JSON; only its presence is shown. */
    @com.fasterxml.jackson.annotation.JsonIgnore
    @Column(name = "entry_photo", columnDefinition = "TEXT")
    private String entryPhoto;

    @com.fasterxml.jackson.annotation.JsonProperty("hasEntryPhoto")
    public boolean hasEntryPhoto() {
        return entryPhoto != null && !entryPhoto.isBlank();
    }

    @com.fasterxml.jackson.annotation.JsonProperty("checkedIn")
    public Boolean getCheckedIn() {
        return isCheckedIn;
    }
}
