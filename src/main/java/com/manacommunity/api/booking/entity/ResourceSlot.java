package com.manacommunity.api.booking.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.DayOfWeek;
import java.time.LocalTime;

/** One bookable slot an amenity's manager has set by hand, for one day of the week or for every day. */
@Entity
@Table(name = "resource_slot", indexes = {
        @Index(name = "idx_resource_slot_resource", columnList = "resource_id, day_of_week")
})
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class ResourceSlot {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "resource_id", nullable = false)
    private Resource resource;

    /** Blank means the slot is offered every day. */
    @Enumerated(EnumType.STRING)
    @Column(name = "day_of_week", length = 15)
    private DayOfWeek dayOfWeek;

    @Column(name = "start_time", nullable = false)
    private LocalTime startTime;

    @Column(name = "end_time", nullable = false)
    private LocalTime endTime;

    @Column(length = 60)
    private String label;
}
