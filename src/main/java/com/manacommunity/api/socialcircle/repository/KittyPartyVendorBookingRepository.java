package com.manacommunity.api.socialcircle.repository;

import com.manacommunity.api.socialcircle.entity.KittyPartyVendorBooking;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface KittyPartyVendorBookingRepository extends JpaRepository<KittyPartyVendorBooking, Long> {

    List<KittyPartyVendorBooking> findByCircleIdOrderByCreatedAtDesc(Long circleId);

    List<KittyPartyVendorBooking> findByBookedByIdOrderByCreatedAtDesc(Long userId);

    Optional<KittyPartyVendorBooking> findByPaymentOrderId(Long paymentOrderId);
}
