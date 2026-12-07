package com.manacommunity.api.finance.office;

import com.manacommunity.api.cfbos.treasury.entity.BankStatementTransaction;
import com.manacommunity.api.cfbos.treasury.parser.CsvBankStatementParser;
import com.manacommunity.api.cfbos.treasury.parser.CsvBankStatementParser.Mapping;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.model.Community;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CsvBankStatementParserTest {

    final CsvBankStatementParser parser = new CsvBankStatementParser();
    final Community community = Community.builder().id(5L).build();

    final String statement = "Account Statement for 123456\n"
            + "Branch,Pune\n"
            + "Txn Date,Value Date,Narration,Chq/Ref No,Withdrawal Amt.,Deposit Amt.,Closing Balance\n"
            + "01/12/2026,01/12/2026,\"UPI-RAVI KUMAR-A-402 MAINT-123456789012\",123456789012,,\"3,500.00\",\"1,23,500.00\"\n"
            + "02/12/2026,02/12/2026,NEFT TO PLUMBER,000321,\"1,200.00\",,\"1,22,300.00\"\n"
            + "03/12/2026,03/12/2026,Interest,,,12.50,\"1,22,312.50\"\n";

    final Mapping debitCredit = new Mapping("Txn Date", "Narration", "Chq/Ref No", "Withdrawal Amt.", "Deposit Amt.", null, null);

    @Test
    void thePreviewFindsTheHeaderRowBelowTheAccountDetails() {
        CsvBankStatementParser.Preview preview = parser.preview(statement);
        assertThat(preview.headers()).startsWith("Txn Date", "Value Date", "Narration");
        assertThat(preview.sample()).hasSize(3);
    }

    @Test
    void creditsAndDebitsAreReadFromSeparateColumns_withIndianNumberFormatting() {
        List<BankStatementTransaction> rows = parser.parse(statement, debitCredit, community);
        assertThat(rows).hasSize(3);
        BankStatementTransaction first = rows.get(0);
        assertThat(first.getEntryType()).isEqualTo("CR");
        assertThat(first.getAmount()).isEqualByComparingTo("3500.00");
        assertThat(first.getTransactionDate()).isEqualTo(LocalDate.of(2026, 12, 1));
        assertThat(first.getReferenceNumber()).isEqualTo("123456789012");
        assertThat(first.getDetectedFlatNumber()).isEqualTo("A-402");
        assertThat(rows.get(1).getEntryType()).isEqualTo("DR");
        assertThat(rows.get(1).getAmount()).isEqualByComparingTo("1200.00");
    }

    @Test
    void oneSignedAmountColumnWorksToo_andAReferenceIsFoundInTheNarrationWhenThereIsNoColumn() {
        String csv = "Date,Description,Amount\n05-12-2026,UPI/987654321098/B 101,\"2,000.00\"\n06-12-2026,ATM,-500\n";
        List<BankStatementTransaction> rows = parser.parse(csv, new Mapping("Date", "Description", null, null, null, "Amount", null), community);
        assertThat(rows.get(0).getEntryType()).isEqualTo("CR");
        assertThat(rows.get(0).getReferenceNumber()).isEqualTo("987654321098");
        assertThat(rows.get(1).getEntryType()).isEqualTo("DR");
        assertThat(rows.get(1).getAmount()).isEqualByComparingTo("500");
    }

    @Test
    void anExplicitDateFormatIsRespected_andABadDateNamesTheLine() {
        String csv = "Date,Narration,Credit\n12/01/2026,x,100\n";
        List<BankStatementTransaction> rows = parser.parse(csv, new Mapping("Date", "Narration", null, null, "Credit", null, "MM/dd/yyyy"), community);
        assertThat(rows.get(0).getTransactionDate()).isEqualTo(LocalDate.of(2026, 12, 1));
        assertThatThrownBy(() -> parser.parse("Date,Narration,Credit\nyesterday,x,100\n", new Mapping("Date", "Narration", null, null, "Credit", null, null), community))
                .isInstanceOf(InvalidInputException.class).hasMessageContaining("Line 2");
    }

    @Test
    void aMissingColumnOrEmptyFileIsRefusedPlainly() {
        assertThatThrownBy(() -> parser.parse(statement, new Mapping("Posting Date", "Narration", null, null, "Deposit Amt.", null, null), community))
                .hasMessageContaining("Posting Date");
        assertThatThrownBy(() -> parser.parse(statement, new Mapping("Txn Date", null, null, null, null, null, null), community))
                .hasMessageContaining("money");
        assertThatThrownBy(() -> parser.preview("")).hasMessageContaining("empty");
    }
}
