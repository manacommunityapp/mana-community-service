package com.manacommunity.api.education.service;

import com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand;
import com.manacommunity.api.cfbos.accounting.engine.CanonicalLedgerPostingService;
import com.manacommunity.api.cfbos.shared.enums.SourceModule;
import com.manacommunity.api.finance.ledger.GeneralLedgerEntryService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class EducationLedgerPostingListener {
    private final GeneralLedgerEntryService ledger;

    @Autowired(required = false)
    private CanonicalLedgerPostingService canonicalPostingService;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void post(EducationLedgerPostingEvent event) {
        ledger.postDoubleEntry(event.communityId(), "EDUCATION_INSTITUTION", event.institutionId(),
                event.debitAccount(), event.creditAccount(), event.amount(), event.description(),
                event.referenceType(), event.referenceId(), event.entryDate());
        if (canonicalPostingService != null && event.communityId() != null && event.amount() != null
                && event.amount().signum() > 0) {
            long docId = Math.abs(UUID.nameUUIDFromBytes(
                    (event.referenceType() + ":" + event.referenceId()).getBytes(StandardCharsets.UTF_8))
                    .getMostSignificantBits());
            canonicalPostingService.postOrSkipIfUninitialized(FinancialPostingCommand.builder()
                    .communityId(event.communityId())
                    .sourceModule(SourceModule.BILLING)
                    .sourceDocumentType("EDU_" + event.referenceType())
                    .sourceDocumentId(docId == 0 ? 1L : docId)
                    .postingType(FinancialPostingCommand.PostingType.PAYMENT_CAPTURED)
                    .baseAmount(event.amount())
                    .entryDate(event.entryDate() != null ? event.entryDate() : LocalDate.now())
                    .narration(event.description())
                    .build());
        }
    }
}
