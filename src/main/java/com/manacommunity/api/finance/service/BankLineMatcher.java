package com.manacommunity.api.finance.service;

import java.math.BigDecimal;
import java.util.regex.Pattern;

/**
 * Decides whether a bank statement credit refers to a particular cheque or invoice.
 * Amount equality alone is never enough: a society raises many identical maintenance amounts.
 */
public final class BankLineMatcher {

    private BankLineMatcher() {
    }

    public static boolean matches(BigDecimal credit, String utr, String description,
                                  BigDecimal recordAmount, String recordReference) {
        if (credit == null || recordAmount == null || credit.compareTo(recordAmount) != 0) {
            return false;
        }
        if (recordReference == null || recordReference.isBlank()) {
            return false;
        }
        String reference = recordReference.trim();
        if (utr != null && reference.equalsIgnoreCase(utr.trim())) {
            return true;
        }
        // Whole token only, so INV-202612-0001 does not match INV-202612-00010.
        return description != null && Pattern
                .compile("(?<![A-Za-z0-9])" + Pattern.quote(reference) + "(?![A-Za-z0-9])", Pattern.CASE_INSENSITIVE)
                .matcher(description)
                .find();
    }
}
