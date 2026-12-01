package com.manacommunity.api.dailyhelp.repository;

import com.manacommunity.api.dailyhelp.entity.FlatAttendanceSession;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface FlatAttendanceSessionRepository extends JpaRepository<FlatAttendanceSession, Long> {
    Optional<FlatAttendanceSession> findByContract_IdAndWorkDate(Long contractId, LocalDate workDate);
    List<FlatAttendanceSession> findByContract_IdAndWorkDateBetween(
            Long contractId, LocalDate startDate, LocalDate endDate);

    @Query("""
           SELECT s FROM FlatAttendanceSession s
           WHERE s.contract.community.id = :communityId
             AND s.contract.flatId = :flatId
             AND s.workDate BETWEEN :startDate AND :endDate
           ORDER BY s.workDate DESC
           """)
    List<FlatAttendanceSession> findFlatAttendanceHistory(
            @Param("communityId") Long communityId,
            @Param("flatId") Long flatId,
            @Param("startDate") LocalDate startDate,
            @Param("endDate") LocalDate endDate);
}
