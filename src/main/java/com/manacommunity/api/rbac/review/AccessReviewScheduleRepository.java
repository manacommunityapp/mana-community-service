package com.manacommunity.api.rbac.review;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;

public interface AccessReviewScheduleRepository extends JpaRepository<AccessReviewSchedule, Long> {

    @Query("SELECT s.communityId FROM AccessReviewSchedule s WHERE s.nextOn <= :today")
    List<Long> findDue(@Param("today") LocalDate today);
}
