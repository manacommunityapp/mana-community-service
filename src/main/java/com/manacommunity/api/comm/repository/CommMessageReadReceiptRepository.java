package com.manacommunity.api.comm.repository;

import com.manacommunity.api.comm.entity.CommMessageReadReceipt;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CommMessageReadReceiptRepository extends JpaRepository<CommMessageReadReceipt, UUID> {

    Optional<CommMessageReadReceipt> findByMessageIdAndUserId(UUID messageId, Long userId);

    List<CommMessageReadReceipt> findByMessageIdIn(List<UUID> messageIds);
}
