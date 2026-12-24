package com.manacommunity.api.healthguard.repository;

import com.manacommunity.api.healthguard.entity.AmbulanceBooking;
import com.manacommunity.api.healthguard.enums.HealthGuardEnums.AmbulanceBookingStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface AmbulanceBookingRepository extends JpaRepository<AmbulanceBooking, Long> {
    Optional<AmbulanceBooking> findTopByUserIdAndStatusInOrderByRequestedAtDesc(Long userId, List<AmbulanceBookingStatus> statuses);
    List<AmbulanceBooking> findByUserIdOrderByRequestedAtDesc(Long userId);
    Optional<AmbulanceBooking> findByIdAndUserId(Long id, Long userId);

    /** Requests raised by residents of one society, newest first. */
    @Query("SELECT b FROM AmbulanceBooking b, AppUser u WHERE u.id = b.userId AND u.community.id = :communityId ORDER BY b.requestedAt DESC")
    List<AmbulanceBooking> findForSociety(@Param("communityId") Long communityId, Pageable page);

    @Query("SELECT b FROM AmbulanceBooking b, AppUser u WHERE b.id = :id AND u.id = b.userId AND u.community.id = :communityId")
    Optional<AmbulanceBooking> findInSociety(@Param("id") Long id, @Param("communityId") Long communityId);
}
