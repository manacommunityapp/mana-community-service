package com.manacommunity.api.config.datasource;

import org.springframework.jdbc.datasource.lookup.AbstractRoutingDataSource;
import org.springframework.transaction.support.TransactionSynchronizationManager;

public class ReadWriteRoutingDataSource extends AbstractRoutingDataSource {

    static final String PRIMARY = "primary";
    static final String REPLICA = "replica";

    @Override
    protected Object determineCurrentLookupKey() {
        if (StickyReadContext.isPrimaryRequired()) {
            return PRIMARY;
        }
        return TransactionSynchronizationManager.isCurrentTransactionReadOnly()
                ? REPLICA
                : PRIMARY;
    }
}
