package com.manacommunity.api.experiences.repository;

import com.manacommunity.api.experiences.entity.ExperienceUserInterestEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface ExperienceUserInterestRepository extends JpaRepository<ExperienceUserInterestEntity, Long> {
    Optional<ExperienceUserInterestEntity> findByUserId(Long userId);
}
