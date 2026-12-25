package com.manacommunity.api.parking.repository;

import com.manacommunity.api.parking.entity.ParkingBooking;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ParkingBookingRepository extends JpaRepository<ParkingBooking, Long> {

    List<ParkingBooking> findByCommunityIdAndStatus(Long communityId, String status);

    /** The booking of a vehicle that is still here, also after a violation was reported on it. */
    default Optional<ParkingBooking> findActiveByVehicle(Long communityId, String vehicleNumber) {
        return findFirstByCommunityIdAndVehicleNumberAndStatusInAndCheckOutTimeIsNullOrderByIdDesc(
                communityId, vehicleNumber, List.of("ACTIVE", "VIOLATION"));
    }

    Optional<ParkingBooking> findFirstByCommunityIdAndVehicleNumberAndStatusInAndCheckOutTimeIsNullOrderByIdDesc(
            Long communityId, String vehicleNumber, List<String> statuses);

    List<ParkingBooking> findByCommunityIdAndWrongParkDetectedTrueAndCheckOutTimeIsNull(Long communityId);

    @Query("SELECT COUNT(b) FROM ParkingBooking b WHERE b.communityId = :communityId AND b.status = 'ACTIVE'")
    long countActiveBookings(@Param("communityId") Long communityId);
}
