package com.manacommunity.api.booking.repository;

import com.manacommunity.api.booking.entity.BookingInvite;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface BookingInviteRepository extends JpaRepository<BookingInvite, Long> {

    List<BookingInvite> findByBookingIdOrderByInvitedAtAsc(Long bookingId);

    List<BookingInvite> findByInviteeIdOrderByInvitedAtDesc(Long inviteeId);

    boolean existsByBookingIdAndInviteeId(Long bookingId, Long inviteeId);
}
