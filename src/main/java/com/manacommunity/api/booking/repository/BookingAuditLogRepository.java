package com.manacommunity.api.booking.repository;

import com.manacommunity.api.booking.entity.BookingAuditLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface BookingAuditLogRepository extends JpaRepository<BookingAuditLog, Long> {

    List<BookingAuditLog> findByBookingIdOrderByCreatedAtDesc(Long bookingId);

    Page<BookingAuditLog> findByBookingIdOrderByCreatedAtDesc(Long bookingId, Pageable pageable);

    List<BookingAuditLog> findByCommunityIdOrderByCreatedAtDesc(Long communityId);
}
