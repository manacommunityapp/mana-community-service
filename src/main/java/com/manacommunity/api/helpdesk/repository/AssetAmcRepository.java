package com.manacommunity.api.helpdesk.repository;

import com.manacommunity.api.helpdesk.entity.AssetAmc;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;

@Repository
public interface AssetAmcRepository extends JpaRepository<AssetAmc, Long> {

    List<AssetAmc> findByAssetId(Long assetId);

    List<AssetAmc> findByStatus(AssetAmc.AmcStatus status);

    /** AMCs expiring within the next {@code days} days (for renewal reminders). */
    @Query("SELECT a FROM AssetAmc a WHERE a.status = 'ACTIVE' AND a.contractEnd <= :deadline")
    List<AssetAmc> findExpiringSoon(@Param("deadline") LocalDate deadline);
}
