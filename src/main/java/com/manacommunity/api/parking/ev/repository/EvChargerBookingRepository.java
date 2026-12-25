package com.manacommunity.api.parking.ev.repository;

import com.manacommunity.api.parking.ev.entity.EvChargerBooking;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;

public interface EvChargerBookingRepository extends JpaRepository<EvChargerBooking, Long> {
    List<EvChargerBooking> findByCommunityIdAndChargerIdAndBookingDateAndStatus(
            Long communityId, Long chargerId, LocalDate bookingDate, String status);
}
