package com.manacommunity.api.finance.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class BankLineMatcherTest {

    private static final BigDecimal DUE = new BigDecimal("4500.00");

    @Test
    @DisplayName("the same amount with no reference is not a match")
    void amountAloneIsNotEnough() {
        assertThat(BankLineMatcher.matches(DUE, "", "NEFT FROM RESIDENT", DUE, "INV-202612-0001")).isFalse();
    }

    @Test
    @DisplayName("the invoice number in the narration matches")
    void matchesInvoiceNumberInNarration() {
        assertThat(BankLineMatcher.matches(new BigDecimal("4500"), "", "UPI/inv-202612-0001/maint",
                DUE, "INV-202612-0001")).isTrue();
    }

    @Test
    @DisplayName("a longer invoice number is a different invoice")
    void doesNotMatchPartOfAnotherNumber() {
        assertThat(BankLineMatcher.matches(DUE, "", "UPI/INV-202612-00010", DUE, "INV-202612-0001")).isFalse();
    }

    @Test
    @DisplayName("a matching reference with a different amount is not a match")
    void amountMustAgree() {
        assertThat(BankLineMatcher.matches(new BigDecimal("4000"), "123456", "", DUE, "123456")).isFalse();
    }
}
