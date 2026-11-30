package com.manacommunity.api.booking.repository;

import com.manacommunity.api.booking.entity.BookingAuditLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface BookingAuditLogRepository extends JpaRepository<BookingAuditLog, Long> {

    List<BookingAuditLog> findByBookingIdOrderByCreatedAtDesc(Long bookingId);

    List<BookingAuditLog> findByCommunityIdOrderByCreatedAtDesc(Long communityId);
}
