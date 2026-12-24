package com.manacommunity.api.guard.repository;

import com.manacommunity.api.guard.entity.ShiftHandover;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.EntityGraph;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface ShiftHandoverRepository extends JpaRepository<ShiftHandover, Long> {
    @EntityGraph(attributePaths = {"items", "createdByUser", "acknowledgedBy"})
    List<ShiftHandover> findByCommunityIdAndShiftDate(Long communityId, LocalDate date);
    @EntityGraph(attributePaths = {"items", "createdByUser", "acknowledgedBy"})
    List<ShiftHandover> findByCommunityIdOrderByCreatedAtDesc(Long communityId);
    @Override
    @EntityGraph(attributePaths = {"items", "createdByUser", "acknowledgedBy"})
    Optional<ShiftHandover> findById(Long id);
}
