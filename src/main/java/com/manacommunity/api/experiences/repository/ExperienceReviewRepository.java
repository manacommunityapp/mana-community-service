package com.manacommunity.api.experiences.repository;

import com.manacommunity.api.experiences.entity.ExperienceReviewEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ExperienceReviewRepository extends JpaRepository<ExperienceReviewEntity, String> {
    List<ExperienceReviewEntity> findByExperienceIdOrderByCreatedAtDesc(String experienceId);
}
