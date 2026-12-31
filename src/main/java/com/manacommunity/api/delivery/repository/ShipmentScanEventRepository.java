package com.manacommunity.api.delivery.repository;

import com.manacommunity.api.delivery.model.ShipmentScanEventEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ShipmentScanEventRepository extends JpaRepository<ShipmentScanEventEntity, Long> {

    List<ShipmentScanEventEntity> findByShipmentPkIdOrderByOccurredAtAscIdAsc(Long shipmentPkId);

    List<ShipmentScanEventEntity> findByShipmentPkIdInOrderByOccurredAtAscIdAsc(List<Long> shipmentPkIds);

    Optional<ShipmentScanEventEntity> findByIdempotencyKey(String idempotencyKey);
}
