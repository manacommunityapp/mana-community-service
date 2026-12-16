package com.manacommunity.api.comm.repository;

import com.manacommunity.api.comm.entity.CommMessageDeliveryReceipt;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CommMessageDeliveryReceiptRepository extends JpaRepository<CommMessageDeliveryReceipt, UUID> {

    Optional<CommMessageDeliveryReceipt> findByMessageIdAndUserId(UUID messageId, Long userId);

    List<CommMessageDeliveryReceipt> findByMessageIdIn(List<UUID> messageIds);
}
