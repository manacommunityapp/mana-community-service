package com.manacommunity.api.survey;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;

/** Records that a resident has answered, so nobody answers twice; it carries no answers. */
@Entity
@Table(name = "survey_participation")
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class SurveyParticipation {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "survey_id", nullable = false)
    private Long surveyId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "answered_on", nullable = false)
    private LocalDate answeredOn;
}
