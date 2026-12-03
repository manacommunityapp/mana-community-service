package com.manacommunity.api.sports.repository;

import com.manacommunity.api.sports.model.SportsCourtSlot;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface SportsCourtSlotRepository extends JpaRepository<SportsCourtSlot, Long> {

    List<SportsCourtSlot> findByCourtIdAndSlotDateOrderByStartTimeAsc(Long courtId, LocalDate slotDate);

    Optional<SportsCourtSlot> findByCourtIdAndSlotDateAndStartTime(Long courtId, LocalDate slotDate, String startTime);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM SportsCourtSlot s WHERE s.id = :id")
    Optional<SportsCourtSlot> findByIdForUpdate(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM SportsCourtSlot s WHERE s.court.id = :courtId AND s.slotDate = :slotDate AND s.startTime = :startTime")
    Optional<SportsCourtSlot> findByCourtIdAndSlotDateAndStartTimeForUpdate(
            @Param("courtId") Long courtId,
            @Param("slotDate") LocalDate slotDate,
            @Param("startTime") String startTime);

    List<SportsCourtSlot> findByStatusAndHeldUntilBefore(String status, LocalDateTime expiryTime);
}
