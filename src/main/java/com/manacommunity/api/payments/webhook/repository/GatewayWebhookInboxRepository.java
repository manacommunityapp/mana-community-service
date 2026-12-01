package com.manacommunity.api.payments.webhook.repository;

import com.manacommunity.api.payments.webhook.entity.GatewayWebhookInbox;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface GatewayWebhookInboxRepository extends JpaRepository<GatewayWebhookInbox, Long> {

    Optional<GatewayWebhookInbox> findByGatewayAndAccountIdAndEventId(
            String gateway, String accountId, String eventId);

    List<GatewayWebhookInbox> findByStatusOrderByReceivedAtAsc(String status);

    List<GatewayWebhookInbox> findByStatusAndRetryCountLessThanOrderByReceivedAtAsc(
            String status, int maxRetries);

    Page<GatewayWebhookInbox> findByGatewayAndAccountIdOrderByReceivedAtDesc(
            String gateway, String accountId, Pageable pageable);

    List<GatewayWebhookInbox> findByStatusAndReceivedAtBefore(String status, LocalDateTime before);

    long countByStatus(String status);
}
