package com.manacommunity.api.staff.repository;

import com.manacommunity.api.staff.entity.AttendanceAnomaly;
import com.manacommunity.api.staff.enums.AnomalyType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.LocalDateTime;
import java.util.List;

public interface AttendanceAnomalyRepository extends JpaRepository<AttendanceAnomaly, Long> {
    List<AttendanceAnomaly> findByCommunityIdAndStatus(Long communityId, String status);
    List<AttendanceAnomaly> findByStaffIdAndAnomalyTypeAndFlaggedAtAfter(Long staffId, AnomalyType type, LocalDateTime after);
    List<AttendanceAnomaly> findByStaffIdAndAnomalyTypeAndStatus(Long staffId, AnomalyType type, String status);
    @Query("SELECT a FROM AttendanceAnomaly a WHERE a.staffId = :sid AND a.anomalyType = :type AND a.status = 'FLAGGED' ORDER BY a.flaggedAt ASC")
    List<AttendanceAnomaly> findPendingOfflinePunches(@Param("sid") Long staffId, @Param("type") AnomalyType type);
    @Query("SELECT a FROM AttendanceAnomaly a WHERE a.status = :status")
    List<AttendanceAnomaly> findAllByStatus(@Param("status") String status);
}
