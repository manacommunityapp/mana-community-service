package com.manacommunity.api.finance.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class FinancialYearStartTest {

    @ParameterizedTest
    @CsvSource({
            "2026-04-01, 2026-04-01",
            "2026-12-31, 2026-04-01",
            "2027-01-01, 2026-04-01",
            "2027-03-31, 2026-04-01",
            "2027-04-01, 2027-04-01"})
    void januaryToMarchBelongToTheYearThatBeganThePreviousApril(LocalDate day, LocalDate start) {
        assertThat(SocietyFinanceService.financialYearStart(day)).isEqualTo(start);
    }
}
