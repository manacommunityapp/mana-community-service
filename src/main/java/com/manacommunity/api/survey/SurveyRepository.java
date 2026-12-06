package com.manacommunity.api.survey;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SurveyRepository extends JpaRepository<Survey, Long> {
    List<Survey> findByCommunityIdOrderByCreatedAtDesc(Long communityId);
}
