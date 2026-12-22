package com.manacommunity.api.repository;

import com.manacommunity.api.model.VehicleCareBooking;
import com.manacommunity.api.user.model.AppUser;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface VehicleCareBookingRepository extends JpaRepository<VehicleCareBooking, Long> {

    Page<VehicleCareBooking> findByResidentOrderByCreatedAtDesc(AppUser resident, Pageable pageable);

    Optional<VehicleCareBooking> findByBookingNumber(String bookingNumber);

    Optional<VehicleCareBooking> findByIdAndResident(Long id, AppUser resident);

    @Query("SELECT b FROM VehicleCareBooking b WHERE b.technician = :tech AND b.status IN :statuses ORDER BY b.createdAt DESC")
    List<VehicleCareBooking> findJobsForTechnician(@Param("tech") AppUser technician, @Param("statuses") List<String> statuses);

    /** Paid bookings nobody has taken yet, in the societies a technician serves. */
    @Query("SELECT b FROM VehicleCareBooking b WHERE b.technician IS NULL AND b.status = 'CONFIRMED' AND b.communityId IN :cids ORDER BY b.slot.slotDate ASC, b.slot.startTime ASC")
    List<VehicleCareBooking> findOpenJobs(@Param("cids") java.util.Collection<Long> communityIds);

    /** Takes an open job for one technician; 0 when someone else got there first. */
    @org.springframework.data.jpa.repository.Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE VehicleCareBooking b SET b.technician = :tech, b.status = 'ASSIGNED' WHERE b.id = :id AND b.technician IS NULL AND b.status = 'CONFIRMED'")
    int claimOpenJob(@Param("id") Long bookingId, @Param("tech") AppUser technician);

    List<VehicleCareBooking> findByStatusAndCreatedAtBefore(String status, java.time.LocalDateTime before);

    @Query("SELECT b FROM VehicleCareBooking b WHERE b.communityId = :cid AND b.status IN :statuses ORDER BY b.slot.slotDate ASC, b.slot.startTime ASC")
    Page<VehicleCareBooking> findByCommunityAndStatuses(@Param("cid") Long communityId, @Param("statuses") List<String> statuses, Pageable pageable);
}
