package com.manacommunity.api.hrm.repository;

import com.manacommunity.api.hrm.entity.HrEmployeeShift;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface HrEmployeeShiftRepository extends JpaRepository<HrEmployeeShift, Long> {

    List<HrEmployeeShift> findByEmployeeIdAndShiftDateBetween(Long employeeId, LocalDate from, LocalDate to);

    @EntityGraph(attributePaths = {"employee", "shift"})
    Page<HrEmployeeShift> findByOrganizationIdAndShiftDate(Long organizationId, LocalDate date, Pageable pageable);

    Optional<HrEmployeeShift> findByEmployeeIdAndShiftDate(Long employeeId, LocalDate shiftDate);

    boolean existsByEmployeeIdAndShiftDate(Long employeeId, LocalDate shiftDate);

    /** Today's assignments nobody has been reminded about yet (candidates for a missed check-in alert). */
    List<HrEmployeeShift> findByShiftDateAndMissedCheckInAlertedAtIsNull(LocalDate shiftDate);

    /** Claims the missed check-in alert for one assignment; 1 for the caller that wins, 0 otherwise. */
    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.transaction.annotation.Transactional
    @org.springframework.data.jpa.repository.Query("UPDATE HrEmployeeShift s SET s.missedCheckInAlertedAt = :at "
            + "WHERE s.id = :id AND s.missedCheckInAlertedAt IS NULL")
    int claimMissedCheckInAlert(@org.springframework.data.repository.query.Param("id") Long id,
                                @org.springframework.data.repository.query.Param("at") java.time.LocalDateTime at);
}
