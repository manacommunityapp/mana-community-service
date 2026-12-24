package com.manacommunity.api.model;

import com.manacommunity.api.model.common.BaseAuditEntity;
import jakarta.persistence.*;
import lombok.*;

/**
 * BUG FIX: Community entity had wrong table name ("communities" vs
 * "community"),
 * String PK instead of BIGSERIAL (Long), missing city/state/type fields,
 * and a spurious inviteCode field not present in the schema.
 *
 * NOTE: inviteCode is kept because CommunityRepository.findByInviteCode() and
 * AuthServiceImpl depend on it (app-level join logic, not a raw DB column).
 * If you want it in DB, add a column; otherwise keep only for in-memory use.
 * Here we keep it as a nullable column to avoid breaking existing logic.
 */
@Entity
@Table(name = "community")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Community extends BaseAuditEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "organization_id")
    private Long organizationId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "organization_id", insertable = false, updatable = false)
    @ToString.Exclude
    private Organization organization;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(nullable = false, length = 40)
    private String type; // APARTMENT, RESIDENTIAL_ASSOCIATION, RWA, COLLEGE, SCHOOL, SPORTS, VENDOR_HUB, OFFICE

    @Column(length = 60)
    private String city;

    @Column(length = 40)
    private String state;

    @Column(length = 100)
    private String area;

    @Column(length = 50)
    private String subtype;
    /**
     * Application-level invite code (not in original schema; added for auth flow).
     */
    @Column(name = "invite_code", unique = true, length = 20)
    private String inviteCode;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "service_zone_id")
    private com.manacommunity.api.fresh.city.model.FreshServiceZone serviceZone;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "sector_id")
    private com.manacommunity.api.fresh.city.model.FreshSector sector;

    @Column(name = "latitude")
    private Double latitude;

    @Column(name = "longitude")
    private Double longitude;

    /** How far from the society's coordinates a mobile attendance punch is accepted; blank means anywhere. */
    @Column(name = "attendance_radius_m")
    private Integer attendanceRadiusMeters;

    /** How many parking slots one flat may hold at a time; blank means no limit. */
    @Column(name = "parking_limit_per_flat")
    private Integer parkingLimitPerFlat;

    /**
     * Soft-delete flag. "Deleting" a community sets this to false instead of
     * removing the row, so historical references (users, events) stay intact.
     */
    @Column(name = "active", nullable = false)
    private Boolean active;

    @PrePersist
    protected void initDefaults() {
        if (active == null) active = true;
    }
}
