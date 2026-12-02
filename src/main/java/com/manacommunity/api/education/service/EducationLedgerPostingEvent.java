package com.manacommunity.api.education.service;

import java.math.BigDecimal;
import java.time.LocalDate;

public record EducationLedgerPostingEvent(Long communityId, Long institutionId,
        String debitAccount, String creditAccount, BigDecimal amount, String description,
        String referenceType, String referenceId, LocalDate entryDate) {}
