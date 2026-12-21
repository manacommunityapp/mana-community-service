package com.manacommunity.api.health.repository;

import com.manacommunity.api.health.entity.HealthDoctor;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface HealthDoctorRepository extends JpaRepository<HealthDoctor, Long> {
    Optional<HealthDoctor> findByProviderId(Long providerId);
    Optional<HealthDoctor> findByAppUserId(Long appUserId);

    /** Holds the doctor until the booking is saved, so two people cannot take the same slot. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from HealthDoctor d where d.id = :id")
    Optional<HealthDoctor> findForBooking(@Param("id") Long id);

    List<HealthDoctor> findByPrimarySpecialtyId(Long specialtyId);
}