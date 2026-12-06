package com.manacommunity.api.survey;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "survey_question")
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class SurveyQuestion {

    public enum Type { SINGLE, MULTI, TEXT, RATING }

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "survey_id", nullable = false)
    private Long surveyId;

    @Column(nullable = false)
    private int position;

    @Column(nullable = false, length = 300)
    private String prompt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Type type;

    /** The choices of a SINGLE or MULTI question, one per line. */
    @Column(length = 2000)
    private String options;

    @Column(nullable = false)
    private boolean required;

    public java.util.List<String> optionList() {
        return options == null || options.isBlank() ? java.util.List.of()
                : java.util.Arrays.stream(options.split("\n")).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }
}
