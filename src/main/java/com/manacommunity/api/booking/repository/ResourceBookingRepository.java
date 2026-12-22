package com.manacommunity.api.booking.repository;

import com.manacommunity.api.booking.entity.ResourceBooking;
import com.manacommunity.api.booking.entity.enums.BookingStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

public interface ResourceBookingRepository extends JpaRepository<ResourceBooking, Long> {

    interface BookingUtilizationInterval {
        Long getResourceId();
        LocalDate getBookingDate();
        LocalTime getStartTime();
        LocalTime getEndTime();
    }

    @Query("""
            SELECT b.resource.id AS resourceId, b.bookingDate AS bookingDate,
                   b.startTime AS startTime, b.endTime AS endTime
            FROM ResourceBooking b
            WHERE b.resource.community.id = :communityId
              AND b.resource.status = com.manacommunity.api.booking.entity.enums.ResourceStatus.ACTIVE
              AND b.resource.deleted = false
              AND b.bookingDate BETWEEN :from AND :to
              AND b.status IN :statuses
            ORDER BY b.bookingDate ASC
            """)
    List<BookingUtilizationInterval> findUtilizationIntervals(
            @Param("communityId") Long communityId,
            @Param("from") LocalDate from,
            @Param("to") LocalDate to,
            @Param("statuses") List<BookingStatus> statuses);

    List<ResourceBooking> findByResourceIdAndBookingDateAndStatusInOrderByStartTimeAsc(
            Long resourceId, LocalDate date, List<BookingStatus> statuses);

    List<ResourceBooking> findByBookedByIdOrderByBookingDateDescStartTimeDesc(Long userId);

    List<ResourceBooking> findByBookedByIdAndStatusOrderByBookingDateDesc(Long userId, BookingStatus status);

    Page<ResourceBooking> findByBookedByIdOrderByBookingDateDescStartTimeDesc(Long userId, Pageable pageable);

    Page<ResourceBooking> findByBookedByIdAndStatusOrderByBookingDateDescStartTimeDesc(
            Long userId, BookingStatus status, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT b FROM ResourceBooking b WHERE b.resource.id = :resourceId " +
           "AND b.bookingDate = :date " +
           "AND b.status IN ('PENDING', 'CONFIRMED', 'CHECKED_IN') " +
           "AND b.startTime < :endTime AND b.endTime > :startTime")
    List<ResourceBooking> findConflicting(
            @Param("resourceId") Long resourceId,
            @Param("date") LocalDate date,
            @Param("startTime") LocalTime startTime,
            @Param("endTime") LocalTime endTime);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT b FROM ResourceBooking b WHERE b.resource.id IN :resourceIds " +
           "AND b.bookingDate = :date " +
           "AND b.status IN ('PENDING', 'CONFIRMED', 'CHECKED_IN') " +
           "AND b.startTime < :endTime AND b.endTime > :startTime")
    List<ResourceBooking> findConflictingForResources(
            @Param("resourceIds") List<Long> resourceIds,
            @Param("date") LocalDate date,
            @Param("startTime") LocalTime startTime,
            @Param("endTime") LocalTime endTime);

    @Query("SELECT b FROM ResourceBooking b WHERE b.status IN ('PENDING', 'CONFIRMED') " +
           "AND b.paymentStatus IN ('PENDING', 'INITIATED') " +
           "AND b.holdExpiresAt IS NOT NULL AND b.holdExpiresAt < :now")
    List<ResourceBooking> findExpiredUnpaidHolds(@Param("now") LocalDateTime now);

    List<ResourceBooking> findByParentBookingIdOrderByBookingDateAsc(Long parentBookingId);

    @Query("SELECT b FROM ResourceBooking b WHERE b.resource.community.id = :communityId " +
           "AND b.bookingDate = :date " +
           "AND b.status IN ('CONFIRMED', 'CHECKED_IN') " +
           "ORDER BY b.resource.name, b.startTime")
    List<ResourceBooking> findTodaysByCommunity(
            @Param("communityId") Long communityId,
            @Param("date") LocalDate date);

    @Query(value = "SELECT b FROM ResourceBooking b WHERE b.resource.community.id = :communityId " +
            "AND b.bookingDate = :date AND b.status IN ('CONFIRMED', 'CHECKED_IN') " +
            "ORDER BY b.resource.name, b.startTime",
            countQuery = "SELECT COUNT(b) FROM ResourceBooking b WHERE b.resource.community.id = :communityId " +
                    "AND b.bookingDate = :date AND b.status IN ('CONFIRMED', 'CHECKED_IN')")
    Page<ResourceBooking> findTodaysByCommunity(
            @Param("communityId") Long communityId,
            @Param("date") LocalDate date,
            Pageable pageable);

    long countByBookedByIdAndResourceIdAndStatusIn(Long userId, Long resourceId, List<BookingStatus> statuses);

    long countByBookedByIdAndStatusIn(Long userId, List<BookingStatus> statuses);

    long countByResourceIdAndBookedByIdInAndStatusIn(Long resourceId, java.util.Collection<Long> userIds,
                                                     java.util.Collection<BookingStatus> statuses);

    long countByResourceIdAndBookedByIdInAndStatusNotInAndBookingDateBetween(
            Long resourceId, java.util.Collection<Long> userIds, java.util.Collection<BookingStatus> statuses,
            java.time.LocalDate from, java.time.LocalDate to);

    /** The same counts across every amenity that shares a booking group, so a group has one quota per flat. */
    long countByResourceIdInAndBookedByIdInAndStatusIn(java.util.Collection<Long> resourceIds, java.util.Collection<Long> userIds,
                                                       java.util.Collection<BookingStatus> statuses);

    long countByResourceIdInAndBookedByIdInAndStatusNotInAndBookingDateBetween(
            java.util.Collection<Long> resourceIds, java.util.Collection<Long> userIds, java.util.Collection<BookingStatus> statuses,
            java.time.LocalDate from, java.time.LocalDate to);

    long countByResourceIdAndBookedByIdAndCancelledByResidentTrueAndCancelledAtBetween(
            Long resourceId, Long userId, java.time.LocalDateTime from, java.time.LocalDateTime to);

    Optional<ResourceBooking> findByBookingNumber(String bookingNumber);

    @Query("SELECT COUNT(b) FROM ResourceBooking b WHERE b.resource.id = :resourceId " +
           "AND b.bookingDate BETWEEN :from AND :to AND b.status = :status")
    long countByResourceIdAndBookingDateBetweenAndStatus(
            @Param("resourceId") Long resourceId,
            @Param("from") LocalDate from,
            @Param("to") LocalDate to,
            @Param("status") BookingStatus status);

    List<ResourceBooking> findByCommunityIdAndBookingDateBetweenOrderByBookingDateAsc(
            Long communityId, LocalDate from, LocalDate to);

    Page<ResourceBooking> findByCommunityIdAndStatusIn(
            Long communityId, List<BookingStatus> statuses, Pageable pageable);

    @Query("SELECT COUNT(b) FROM ResourceBooking b WHERE b.resource.community.id = :communityId " +
            "AND b.bookingDate = :date AND b.status IN :statuses")
    long countFacilityBookingsForDate(@Param("communityId") Long communityId,
                                      @Param("date") LocalDate date,
                                      @Param("statuses") List<BookingStatus> statuses);

    @Query("SELECT COUNT(b) FROM ResourceBooking b WHERE b.resource.community.id = :communityId " +
            "AND b.bookingDate BETWEEN :from AND :to AND b.status IN :statuses")
    long countFacilityBookingsForPeriod(@Param("communityId") Long communityId,
                                        @Param("from") LocalDate from,
                                        @Param("to") LocalDate to,
                                        @Param("statuses") List<BookingStatus> statuses);

    @Query("SELECT COUNT(b) FROM ResourceBooking b WHERE b.status = " +
            "com.manacommunity.api.booking.entity.enums.BookingStatus.COMPLETED " +
            "AND b.updatedAt BETWEEN :from AND :to")
    long countCompletedPlatformBookings(@Param("from") java.time.LocalDateTime from,
                                        @Param("to") java.time.LocalDateTime to);

    List<ResourceBooking> findByPaymentOrderId(Long paymentOrderId);
}
