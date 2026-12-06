package com.manacommunity.api.survey;

import jakarta.persistence.*;
import lombok.*;

/** One answer to one question; the respondent is left blank on an anonymous survey. */
@Entity
@Table(name = "survey_answer")
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class SurveyAnswer {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "survey_id", nullable = false)
    private Long surveyId;

    @Column(name = "question_id", nullable = false)
    private Long questionId;

    @Column(name = "respondent_id")
    private Long respondentId;

    @Column(name = "answer_text", length = 2000)
    private String answerText;

    @Column(name = "answer_number")
    private Integer answerNumber;
}
