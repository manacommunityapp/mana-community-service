package com.manacommunity.api.calendar.repository;

import com.manacommunity.api.calendar.model.CalendarDomain;
import com.manacommunity.api.calendar.model.CalendarEventItem;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;

@Repository
public interface CalendarEventRepository extends JpaRepository<CalendarEventItem, Long> {

    @Query("SELECT e FROM CalendarEventItem e WHERE e.communityId = :communityId " +
            "AND e.startTime <= :to AND e.endTime >= :from ORDER BY e.startTime ASC")
    List<CalendarEventItem> findOverlappingCommunityEvents(
            @Param("communityId") Long communityId,
            @Param("from") LocalDateTime from,
            @Param("to") LocalDateTime to
    );

    @Query("SELECT e FROM CalendarEventItem e WHERE e.communityId = :communityId AND e.domain = :domain " +
            "AND e.startTime <= :to AND e.endTime >= :from ORDER BY e.startTime ASC")
    List<CalendarEventItem> findOverlappingCommunityEventsByDomain(
            @Param("communityId") Long communityId,
            @Param("domain") CalendarDomain domain,
            @Param("from") LocalDateTime from,
            @Param("to") LocalDateTime to
    );
}
