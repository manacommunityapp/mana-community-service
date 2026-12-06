package com.manacommunity.api.survey;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SurveyParticipationRepository extends JpaRepository<SurveyParticipation, Long> {
    boolean existsBySurveyIdAndUserId(Long surveyId, Long userId);

    long countBySurveyId(Long surveyId);

    List<SurveyParticipation> findByUserId(Long userId);
}
