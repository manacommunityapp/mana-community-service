package com.manacommunity.api.experiences.repository;

import com.manacommunity.api.experiences.entity.ExperienceWaitlistEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ExperienceWaitlistRepository extends JpaRepository<ExperienceWaitlistEntity, String> {
    long countByExperienceId(String experienceId);
    List<ExperienceWaitlistEntity> findByExperienceIdOrderByPositionAsc(String experienceId);
}
