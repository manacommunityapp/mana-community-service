package com.manacommunity.api.homeservice.repository;

import com.manacommunity.api.homeservice.model.entity.HomeServiceBookingEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

@Repository("homeServiceBookingRepository")
public interface HomeServiceBookingRepository extends JpaRepository<HomeServiceBookingEntity, String> {
    /** True when {@code residentUserId} booked a job whose before or after photo is stored at an address ending in {@code /ref}. */
    @Query("select count(b) > 0 from HomeServiceBookingEntity b where b.residentUserId = :resident and (b.beforePhotoUrl like concat('%/', :ref) or b.afterPhotoUrl like concat('%/', :ref))")
    boolean residentHasPhoto(@Param("resident") String residentUserId, @Param("ref") String ref);

    List<HomeServiceBookingEntity> findByResidentUserIdOrderByCreatedAtDesc(String residentUserId);
    List<HomeServiceBookingEntity> findByResidentUserIdAndCommunityIdOrderByCreatedAtDesc(String residentUserId, String communityId);
    List<HomeServiceBookingEntity> findByWorkerIdOrderByCreatedAtDesc(String workerId);
    List<HomeServiceBookingEntity> findByWorkerIdAndCommunityIdOrderByCreatedAtDesc(String workerId, String communityId);
    List<HomeServiceBookingEntity> findByWorkerIdInAndCommunityIdOrderByStartDateAscStartTimeAsc(java.util.Collection<String> workerIds, String communityId);
    List<HomeServiceBookingEntity> findByCommunityIdOrderByCreatedAtDesc(String communityId);
    long countByCommunityIdAndStatusIn(String communityId, List<com.manacommunity.api.homeservice.model.enums.HomeServiceBookingStatus> statuses);

    /** Open bookings at the same time on a day both cover. One without an end date repeats, unless it is a single visit. */
    @Query("SELECT b FROM HomeServiceBookingEntity b WHERE b.workerId = :workerId " +
           "AND b.status IN ('REQUESTED', 'CONFIRMED', 'IN_PROGRESS') " +
           "AND b.startTime < :endTime AND b.endTime > :startTime " +
           "AND b.startDate <= :lastDate " +
           "AND (b.endDate >= :firstDate OR (b.endDate IS NULL AND (b.bookingType <> 'ONE_TIME' OR b.startDate >= :firstDate)))")
    List<HomeServiceBookingEntity> findConflictingBookings(
            @Param("workerId") String workerId,
            @Param("firstDate") LocalDate firstDate,
            @Param("lastDate") LocalDate lastDate,
            @Param("startTime") LocalTime startTime,
            @Param("endTime") LocalTime endTime
    );
}
