package com.manacommunity.api.accounting.repository;

import com.manacommunity.api.accounting.entity.TallySyncConflictEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.UUID;

public interface TallySyncConflictRepository extends JpaRepository<TallySyncConflictEntity, UUID> {

    List<TallySyncConflictEntity> findBySocietyIdAndResolutionStatusOrderByCreatedAtDesc(
            Long societyId, String resolutionStatus);

    Page<TallySyncConflictEntity> findBySocietyIdAndResolutionStatusOrderByCreatedAtDesc(
            Long societyId, String resolutionStatus, Pageable pageable);

    long countBySocietyIdAndResolutionStatus(Long societyId, String resolutionStatus);
}
