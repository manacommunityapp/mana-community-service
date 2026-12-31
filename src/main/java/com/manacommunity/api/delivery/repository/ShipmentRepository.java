package com.manacommunity.api.delivery.repository;

import com.manacommunity.api.delivery.model.ShipmentEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ShipmentRepository extends JpaRepository<ShipmentEntity, Long> {

    Optional<ShipmentEntity> findByShipmentIdAndCommunityId(String shipmentId, Long communityId);

    Optional<ShipmentEntity> findByOrderIdAndCommunityId(String orderId, Long communityId);

    Optional<ShipmentEntity> findByOrderNumberAndCommunityId(String orderNumber, Long communityId);

    Optional<ShipmentEntity> findByMarketOrderIdAndCommunityId(Long marketOrderId, Long communityId);

    List<ShipmentEntity> findByCommunityIdOrderByCreatedAtDesc(Long communityId);

    List<ShipmentEntity> findByCommunityIdAndVendorIdInOrderByCreatedAtDesc(
            Long communityId, Collection<Long> vendorIds);

    List<ShipmentEntity> findByCommunityIdAndShipmentIdIn(Long communityId, Collection<String> shipmentIds);

    List<ShipmentEntity> findByCommunityIdAndBatchIdOrderByCreatedAtAsc(Long communityId, String batchId);

    List<ShipmentEntity> findByCommunityIdAndStatusInOrderBySlaDeadlineAsc(
            Long communityId, Collection<String> statuses);

    Optional<ShipmentEntity> findByCommunityIdAndPackageQrTokenIgnoreCase(Long communityId, String packageQrToken);
}
