package com.manacommunity.api.experiences.repository;

import com.manacommunity.api.experiences.entity.ExperienceBookingEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ExperienceBookingRepository extends JpaRepository<ExperienceBookingEntity, String> {
    List<ExperienceBookingEntity> findByUserIdOrderByCreatedAtDesc(Long userId);
    List<ExperienceBookingEntity> findByExperienceIdOrderByCreatedAtDesc(String experienceId);
    Optional<ExperienceBookingEntity> findByBookingIdAndUserId(String bookingId, Long userId);
}
