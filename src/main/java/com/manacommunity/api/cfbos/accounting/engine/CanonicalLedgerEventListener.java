package com.manacommunity.api.cfbos.accounting.engine;

import com.manacommunity.api.cfbos.accounting.event.FinancialPostingEvent;
import com.manacommunity.api.platform.outbox.DomainEventPublisher;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Consumes {@link FinancialPostingEvent}s emitted by business modules after the
 * originating business transaction commits, routing them through
 * {@link CanonicalLedgerPostingService}. If a transient error occurs after commit,
 * the command is persisted to {@link DomainEventPublisher} for automatic outbox retry.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CanonicalLedgerEventListener {

    private final CanonicalLedgerPostingService postingService;

    @Autowired(required = false)
    private DomainEventPublisher domainEventPublisher;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onFinancialPosting(FinancialPostingEvent event) {
        if (event == null || event.command() == null) {
            return;
        }
        try {
            postingService.postOrSkipIfUninitialized(event.command());
        } catch (Exception ex) {
            log.error("[CANONICAL-LEDGER] Failed to post event {}:{} community={}: {}",
                    event.command().getSourceDocumentType(),
                    event.command().getSourceDocumentId(),
                    event.command().getCommunityId(),
                    ex.getMessage(), ex);
            if (domainEventPublisher != null) {
                try {
                    String aggregateId = event.command().getSourceDocumentType()
                            + ":" + event.command().getSourceDocumentId();
                    domainEventPublisher.publish(
                            "LEDGER_POSTING",
                            aggregateId,
                            "LedgerPostingRetryRequested",
                            event.command(),
                            event.command().getCommunityId());
                } catch (Exception outboxEx) {
                    log.error("[CANONICAL-LEDGER] Outbox fallback also failed for {}:{}: {}",
                            event.command().getSourceDocumentType(),
                            event.command().getSourceDocumentId(),
                            outboxEx.getMessage());
                }
            }
        }
    }
}
