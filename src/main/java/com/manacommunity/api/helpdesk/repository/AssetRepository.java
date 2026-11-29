package com.manacommunity.api.helpdesk.repository;

import com.manacommunity.api.helpdesk.entity.Asset;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Repository
public interface AssetRepository extends JpaRepository<Asset, Long> {

    List<Asset> findByCommunityIdAndStatus(Long communityId, Asset.AssetStatus status);

    List<Asset> findByCommunityId(Long communityId);

    Optional<Asset> findByAssetTag(String assetTag);

    /** Assets whose warranty expires within the given date range — for expiry alerts. */
    List<Asset> findByCommunityIdAndWarrantyExpiryDateBetween(Long communityId, LocalDate from, LocalDate to);
}
