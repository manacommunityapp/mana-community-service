package com.manacommunity.api.model;

import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "cpos_crm_prelaunch_registration")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CposCrmPrelaunchRegistration {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "community_id", nullable = false)
    private Community community;

    @Column(name = "project_name", nullable = false, length = 160)
    private String projectName;

    @Column(name = "full_name", nullable = false, length = 200)
    private String fullName;

    @Column(nullable = false, length = 40)
    private String phone;

    @Column(length = 255)
    private String email;

    @Column(name = "preferred_config", length = 60)
    private String preferredConfig;

    @Column(name = "budget_lakhs", nullable = false)
    @Builder.Default
    private Integer budgetLakhs = 0;

    @Column(nullable = false, length = 60)
    @Builder.Default
    private String source = "PRE_LAUNCH";

    @Column(nullable = false, length = 30)
    @Builder.Default
    private String status = "REGISTERED"; // REGISTERED | INVITED | CONVERTED

    @Column(name = "converted_lead_id")
    private Long convertedLeadId;

    @Column(length = 1000)
    private String notes;

    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private LocalDateTime createdAt = LocalDateTime.now();
}
