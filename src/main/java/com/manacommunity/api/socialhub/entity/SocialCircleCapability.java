package com.manacommunity.api.socialhub.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.OffsetDateTime;
import java.util.Map;

@Entity
@IdClass(SocialCircleCapabilityId.class)
@Table(name = "social_circle_capability", schema = "manacommunity")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SocialCircleCapability {

    @Id
    @Column(name = "circle_id", nullable = false)
    private Long circleId;

    @Id
    @Column(name = "capability_code", nullable = false, length = 40)
    private String capabilityCode;

    @Column(nullable = false)
    @Builder.Default
    private Boolean enabled = false;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "config_json", columnDefinition = "jsonb")
    private Map<String, Object> configJson;

    @Column(name = "enabled_by_user_id")
    private Long enabledByUserId;

    @Column(name = "enabled_at")
    private OffsetDateTime enabledAt;
}
