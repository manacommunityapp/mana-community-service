package com.manacommunity.api.cfbos.accounting.event;

import com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand;

/**
 * Spring domain event published by business modules inside their transaction
 * and consumed by {@code CanonicalLedgerEventListener} after commit.
 */
public record FinancialPostingEvent(FinancialPostingCommand command) {
}
