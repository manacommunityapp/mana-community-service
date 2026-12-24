package com.manacommunity.api.finance.office;

import com.manacommunity.api.cfbos.treasury.dto.BankStatementUploadResponse;
import com.manacommunity.api.cfbos.treasury.entity.BankStatementTransaction;
import com.manacommunity.api.cfbos.treasury.parser.Camt053BankStatementParser;
import com.manacommunity.api.cfbos.treasury.parser.Mt940BankStatementParser;
import com.manacommunity.api.cfbos.treasury.repository.BankStatementTransactionRepository;
import com.manacommunity.api.cfbos.treasury.service.BankStatementReconciliationService;
import com.manacommunity.api.finance.entity.ChequePaymentRecord;
import com.manacommunity.api.finance.repository.ChequePaymentRecordRepository;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.model.Invoice;
import com.manacommunity.api.repository.InvoiceRepository;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** A bank credit is matched only when exactly one unused paid invoice or cleared cheque fits it. */
class BankStatementMatchingTest {

    private final BankStatementTransactionRepository lines = mock(BankStatementTransactionRepository.class);
    private final InvoiceRepository invoices = mock(InvoiceRepository.class);
    private final ChequePaymentRecordRepository cheques = mock(ChequePaymentRecordRepository.class);
    private final BankStatementReconciliationService service = new BankStatementReconciliationService(
            new Mt940BankStatementParser(), new Camt053BankStatementParser(), lines);
    private final List<BankStatementTransaction> stored = new ArrayList<>();
    private final Community community = Community.builder().id(1L).name("Palm Meadows").type("APARTMENT").build();

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "invoiceRepository", invoices);
        ReflectionTestUtils.setField(service, "chequeRepository", cheques);
        when(cheques.findByCommunityIdAndStatusOrderByCreatedAtDesc(1L, "CLEARED")).thenReturn(List.of());
        when(lines.findByCommunityId(1L)).thenAnswer(i -> new ArrayList<>(stored));
        when(lines.saveAll(anyList())).thenAnswer(i -> { stored.addAll(i.getArgument(0)); return i.getArgument(0); });
    }

    private static String line(String date, String type, String amount, String ref, String narration) {
        return ":61:" + date + type + amount + "NTRF//" + ref + "\n:86:" + narration + "\n";
    }

    private void paid(Invoice... list) {
        when(invoices.findByCommunityIdAndStatusOrderByGeneratedAtDesc(eq(1L), eq("PAID"), any()))
                .thenReturn(new PageImpl<>(List.of(list)));
    }

    private static Invoice invoice(long id, String number, String paidOn) {
        Invoice inv = new Invoice();
        inv.setId(id);
        inv.setInvoiceNumber(number);
        inv.setResident(AppUser.builder().id(9L).flatNo("A-101").build());
        inv.setTotalAmount(new BigDecimal("3500.00"));
        inv.setPaidAt(LocalDate.parse(paidOn).atTime(10, 0));
        return inv;
    }

    private BankStatementUploadResponse upload(String content) {
        return service.processStatement(content, "statement.sta", community);
    }

    @Test
    void identicalMonthlyAmountsMatchTheInvoicePaidThatMonth() {
        paid(invoice(12, "INV202612A", "2026-12-05"), invoice(11, "INV202611A", "2026-11-05"));
        upload(line("261106", "C", "3500,00", "UTR900001", "MAINT A-101"));
        assertThat(stored.get(0).getMatchedInvoiceId()).isEqualTo(11L);
    }

    @Test
    void twoInvoicesThatBothFitAreLeftForAPersonUnlessTheReferenceDecides() {
        paid(invoice(12, "INV202612A", "2026-12-05"), invoice(11, "INV202611A", "2026-12-04"));
        assertThat(upload(line("261206", "C", "3500,00", "UTR900001", "MAINT A-101")).getAutoMatchedCount()).isZero();
        upload(line("261206", "C", "3500,00", "INV202611A", "MAINT A-101"));
        assertThat(stored.get(1).getMatchedInvoiceId()).isEqualTo(11L);
    }

    @Test
    void anInvoiceIsMatchedOnceAcrossUploads() {
        paid(invoice(12, "INV202612A", "2026-12-05"));
        assertThat(upload(line("261205", "C", "3500,00", "UTR900001", "MAINT A-101")).getAutoMatchedCount()).isEqualTo(1);
        assertThat(upload(line("261206", "C", "3500,00", "UTR900002", "MAINT A-101")).getAutoMatchedCount()).isZero();
    }

    @Test
    void twoChequesWithTheSameNumberAndAmountAreLeftForAPerson() {
        paid();
        ChequePaymentRecord one = ChequePaymentRecord.builder().id(1L).invoiceId(11L).chequeNumber("004512").amount(new BigDecimal("3500.00")).build();
        ChequePaymentRecord two = ChequePaymentRecord.builder().id(2L).invoiceId(12L).chequeNumber("004512").amount(new BigDecimal("3500.00")).build();
        when(cheques.findByCommunityIdAndStatusOrderByCreatedAtDesc(1L, "CLEARED")).thenReturn(List.of(one, two), List.of(one));
        assertThat(upload(line("261205", "C", "3500,00", "004512", "CLG")).getAutoMatchedCount()).isZero();
        assertThat(upload(line("261207", "C", "3500,00", "004512", "CLG")).getAutoMatchedCount()).isEqualTo(1);
    }

    @Test
    void debitsAndPartPaymentsAreNotMatched() {
        paid(invoice(12, "INV202612A", "2026-12-05"));
        assertThat(upload(line("261205", "D", "3500,00", "UTR900001", "REFUND A-101")
                + line("261205", "C", "2000,00", "UTR900002", "MAINT A-101")).getAutoMatchedCount()).isZero();
    }

    @Test
    void theSameStatementTwiceIsImportedOnceAndTwinLinesAreBothKept() {
        paid();
        String twins = line("261205", "C", "500,00", "CASHDEP", "GUEST") + line("261205", "C", "500,00", "CASHDEP", "GUEST");
        assertThat(upload(twins).getTotalParsed()).isEqualTo(2);
        assertThat(upload(twins).getTotalParsed()).isZero();
        assertThat(stored).hasSize(2);
    }
}
