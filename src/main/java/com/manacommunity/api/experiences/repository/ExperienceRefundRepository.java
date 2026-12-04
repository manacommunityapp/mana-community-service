package com.manacommunity.api.experiences.repository;

import com.manacommunity.api.experiences.entity.ExperienceRefundEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ExperienceRefundRepository extends JpaRepository<ExperienceRefundEntity, String> {
    List<ExperienceRefundEntity> findByBookingIdOrderByCreatedAtDesc(String bookingId);
}
