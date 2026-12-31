package com.manacommunity.api.delivery.repository;

import com.manacommunity.api.delivery.model.ShipmentBatchEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface ShipmentBatchRepository extends JpaRepository<ShipmentBatchEntity, Long> {

    Optional<ShipmentBatchEntity> findByBatchIdAndCommunityId(String batchId, Long communityId);

    Optional<ShipmentBatchEntity> findByManifestCodeIgnoreCaseAndCommunityId(String manifestCode, Long communityId);

    Optional<ShipmentBatchEntity> findByIdempotencyKey(String idempotencyKey);

    Optional<ShipmentBatchEntity> findByHandoverIdempotencyKey(String handoverIdempotencyKey);
}
