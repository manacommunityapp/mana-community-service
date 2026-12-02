package com.manacommunity.api.education.service;

import com.manacommunity.api.finance.ledger.GeneralLedgerEntryService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
@RequiredArgsConstructor
public class EducationLedgerPostingListener {
    private final GeneralLedgerEntryService ledger;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void post(EducationLedgerPostingEvent event) {
        ledger.postDoubleEntry(event.communityId(), "EDUCATION_INSTITUTION", event.institutionId(),
                event.debitAccount(), event.creditAccount(), event.amount(), event.description(),
                event.referenceType(), event.referenceId(), event.entryDate());
    }
}
