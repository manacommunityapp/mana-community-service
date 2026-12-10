package com.manacommunity.api.projects.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;

@Entity
@Table(name = "cp_project_milestone")
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class CommunityProjectMilestone {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "project_id", nullable = false)
    private Long projectId;

    @Column(nullable = false, length = 160)
    private String title;

    @Column(length = 1000)
    private String description;

    @Column(name = "due_date", nullable = false)
    private LocalDate dueDate;

    @Column(name = "completed_date")
    private LocalDate completedDate;

    @Column(name = "progress_percent", nullable = false)
    private int progressPercent;

    @Column(name = "assigned_to", length = 160)
    private String assignedTo;
}
