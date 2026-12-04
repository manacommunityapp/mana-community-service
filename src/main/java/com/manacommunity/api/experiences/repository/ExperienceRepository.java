package com.manacommunity.api.experiences.repository;

import com.manacommunity.api.experiences.entity.ExperienceEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ExperienceRepository extends JpaRepository<ExperienceEntity, String> {
    List<ExperienceEntity> findByCommunityIdOrderByStartDateAsc(Long communityId);
    List<ExperienceEntity> findByOrganizerUserIdOrderByCreatedAtDesc(Long organizerUserId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT e FROM ExperienceEntity e WHERE e.id = :id")
    Optional<ExperienceEntity> findByIdForUpdate(@Param("id") String id);
}
