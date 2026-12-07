package com.manacommunity.api.booking.repository;

import com.manacommunity.api.booking.entity.ResourceSlot;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface ResourceSlotRepository extends JpaRepository<ResourceSlot, Long> {

    List<ResourceSlot> findByResourceIdOrderByDayOfWeekAscStartTimeAsc(Long resourceId);

    @Modifying
    @Query("DELETE FROM ResourceSlot s WHERE s.resource.id = :resourceId")
    void deleteAllForResource(@Param("resourceId") Long resourceId);
}
