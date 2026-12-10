package com.manacommunity.api.finance.office;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.finance.service.ErpPdfGeneratorService;
import com.manacommunity.api.finance.service.UpiQr;
import com.manacommunity.api.service.IdempotentBillingService;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class BooksAndSettingsTest {

    private final AppUser office = FinanceTestUsers.user(2, "TREASURER", 5);
    private final LocalDate today = LocalDate.of(2026, 12, 7);

    // ── billing settings ─────────────────────────────────────────────────

    private final CommunityBillingSettingsRepository settingsRepo = mock(CommunityBillingSettingsRepository.class);
    private final BillingSettingsService settings = new BillingSettingsService(settingsRepo);

    private static BillingSettingsService.Input input(String type, String value, String upi, boolean qr) {
        return new BillingSettingsService.Input("Green Acres RWA", "1 Main Road", "29ABCDE1234F1Z5", "Pay by the due date.", upi,
                qr, true, type, new BigDecimal(value), 5, null, 15);
    }

    @Test
    @DisplayName("settings are saved for the society, with a late fee rule and UPI QR switched on")
    void savesSettings() {
        when(settingsRepo.save(any())).thenAnswer(call -> call.getArgument(0));
        CommunityBillingSettings saved = settings.save(office, input("percent", "2", "greenacres@okbank", true));
        assertThat(saved.getCommunityId()).isEqualTo(5L);
        assertThat(saved.getLateFeeType()).isEqualTo("PERCENT");
        assertThat(saved.isShowUpiQr()).isTrue();
        assertThat(saved.isAutoUseAdvance()).isTrue();
    }

    @Test
    @DisplayName("bad late fee rules, UPI ids, GSTINs and non-office users are refused")
    void settingsRefusals() {
        assertThatThrownBy(() -> settings.save(office, input("PERCENT", "150", null, false))).hasMessageContaining("100");
        assertThatThrownBy(() -> settings.save(office, input("FIXED", "0", null, false))).hasMessageContaining("late fee amount");
        assertThatThrownBy(() -> settings.save(office, input("NONE", "0", "not a upi id", false))).hasMessageContaining("name@bank");
        assertThatThrownBy(() -> settings.save(office, input("NONE", "0", null, true))).hasMessageContaining("UPI ID");
        assertThatThrownBy(() -> settings.save(FinanceTestUsers.user(1, "RESIDENT", 5), input("NONE", "0", null, false)))
                .isInstanceOf(UnauthorizedActionException.class);
        assertThatThrownBy(() -> settings.save(office, new BillingSettingsService.Input(null, null, "BADGSTIN", null, null, false, false,
                "NONE", BigDecimal.ZERO, 0, null, 15))).hasMessageContaining("GSTIN");
        assertThatThrownBy(() -> settings.save(office, new BillingSettingsService.Input(null, null, null, null, null, false, false,
                "NONE", BigDecimal.ZERO, 0, null, 15, false, new BigDecimal("-1"), null))).hasMessageContaining("negative");
        assertThatThrownBy(() -> settings.save(office, new BillingSettingsService.Input(null, null, null, null, null, false, false,
                "NONE", BigDecimal.ZERO, 0, null, 15, false, BigDecimal.ZERO, BigDecimal.ZERO))).hasMessageContaining("positive");

        when(settingsRepo.save(any())).thenAnswer(call -> call.getArgument(0));
        CommunityBillingSettings gstSaved = settings.save(office, new BillingSettingsService.Input(
                "Green Acres RWA", "1 Main Road", "29ABCDE1234F1Z5", null, null, false, false,
                "NONE", BigDecimal.ZERO, 0, null, 15, false, new BigDecimal("1500000.00"), new BigDecimal("2000000.00")));
        assertThat(gstSaved.getGstRegistered()).isFalse();
        assertThat(gstSaved.getAnnualTurnover()).isEqualByComparingTo("1500000.00");
        assertThat(gstSaved.getGstTurnoverThreshold()).isEqualByComparingTo("2000000.00");
    }

    // ── fixed deposits ───────────────────────────────────────────────────

    private final FixedDepositRepository depositRepo = mock(FixedDepositRepository.class);
    private final FixedDepositService deposits = new FixedDepositService(depositRepo);

    private static FixedDeposit deposit(String compounding) {
        return FixedDeposit.builder().id(1L).communityId(5L).bankName("State Bank").principal(new BigDecimal("100000"))
                .interestRate(new BigDecimal("7")).startDate(LocalDate.of(2026, 1, 1)).maturityDate(LocalDate.of(2027, 1, 1))
                .compounding(compounding).status(FixedDeposit.Status.ACTIVE).build();
    }

    @Test
    @DisplayName("a deposit's value is simple or compounded interest, and one past maturity shows as matured")
    void depositValues() {
        assertThat(FixedDepositService.valueOn(deposit("SIMPLE"), LocalDate.of(2027, 1, 1))).isEqualByComparingTo("107000.00");
        BigDecimal quarterly = FixedDepositService.valueOn(deposit("QUARTERLY"), LocalDate.of(2027, 1, 1));
        assertThat(quarterly).isBetween(new BigDecimal("107180"), new BigDecimal("107190"));

        FixedDepositService.View halfway = FixedDepositService.view(deposit("SIMPLE"), LocalDate.of(2026, 7, 2));
        assertThat(halfway.accruedInterest()).isBetween(new BigDecimal("3480"), new BigDecimal("3520"));
        assertThat(halfway.deposit().getStatus()).isEqualTo(FixedDeposit.Status.ACTIVE);

        FixedDepositService.View past = FixedDepositService.view(deposit("SIMPLE"), LocalDate.of(2027, 3, 1));
        assertThat(past.deposit().getStatus()).isEqualTo(FixedDeposit.Status.MATURED);
        assertThat(past.accruedInterest()).isEqualByComparingTo("7000.00");
        assertThat(past.daysToMaturity()).isNegative();
    }

    @Test
    @DisplayName("a deposit is added with checked terms, listed in a summary and can be closed once")
    void depositRegister() {
        when(depositRepo.save(any())).thenAnswer(call -> call.getArgument(0));
        FixedDeposit added = deposits.add(office, new FixedDepositService.Input("State Bank", "FD 9981", new BigDecimal("500000"),
                new BigDecimal("7.25"), "2026-06-01", "2027-06-01", "quarterly", "Sinking fund", true, null));
        assertThat(added.getCompounding()).isEqualTo("QUARTERLY");
        assertThat(added.getStatus()).isEqualTo(FixedDeposit.Status.ACTIVE);
        assertThatThrownBy(() -> deposits.add(office, new FixedDepositService.Input("SBI", null, new BigDecimal("1"),
                new BigDecimal("7"), "2026-06-01", "2026-05-01", null, null, null, null))).hasMessageContaining("mature after");
        assertThatThrownBy(() -> deposits.add(office, new FixedDepositService.Input("SBI", null, BigDecimal.ZERO,
                new BigDecimal("7"), "2026-06-01", "2027-05-01", null, null, null, null))).isInstanceOf(InvalidInputException.class);

        when(depositRepo.findByCommunityIdOrderByMaturityDateAsc(5L)).thenReturn(List.of(deposit("SIMPLE")));
        FixedDepositService.Summary summary = deposits.summary(office, LocalDate.of(2026, 7, 2));
        assertThat(summary.active()).isEqualTo(1);
        assertThat(summary.principal()).isEqualByComparingTo("100000");

        FixedDeposit open = deposit("SIMPLE");
        when(depositRepo.findById(1L)).thenReturn(Optional.of(open));
        deposits.close(office, 1L, "2027-01-02", new BigDecimal("107000"));
        assertThat(open.getStatus()).isEqualTo(FixedDeposit.Status.CLOSED);
        assertThatThrownBy(() -> deposits.close(office, 1L, "2027-01-02", new BigDecimal("107000"))).hasMessageContaining("already closed");
    }

    // ── petty cash ───────────────────────────────────────────────────────

    private final PettyCashEntryRepository cashRepo = mock(PettyCashEntryRepository.class);
    private final PettyCashService cash = new PettyCashService(cashRepo);
    private final java.util.List<PettyCashEntry> stored = new java.util.ArrayList<>();

    private void wireCashBox() {
        when(cashRepo.save(any())).thenAnswer(call -> {
            PettyCashEntry e = call.getArgument(0);
            if (e.getId() == null) {
                e.setId((long) stored.size() + 1);
                stored.add(e);
            }
            return e;
        });
        when(cashRepo.findById(any())).thenAnswer(call ->
                stored.stream().filter(e -> e.getId().equals(call.getArgument(0))).findFirst());
        when(cashRepo.findByCommunityIdAndStatus(any(), any())).thenAnswer(call ->
                stored.stream().filter(e -> e.getStatus() == call.getArgument(1)).toList());
        when(cashRepo.findByCommunityIdAndEntryDateBetweenOrderByEntryDateAscIdAsc(any(), any(), any())).thenAnswer(call ->
                stored.stream().filter(e -> !e.getEntryDate().isBefore(call.getArgument(1)) && !e.getEntryDate().isAfter(call.getArgument(2))).toList());
    }

    private static PettyCashService.Input entry(String kind, String amount, String date) {
        return new PettyCashService.Input(kind, new BigDecimal(amount), date, "Stationery", "Printer paper", "Shop", null);
    }

    @Test
    @DisplayName("cash goes in, small payments come out, and the box cannot go below zero")
    void pettyCashBox() {
        wireCashBox();
        cash.add(office, entry("receipt", "5000", "2026-12-01"), today);
        PettyCashEntry spend = cash.add(office, entry("payment", "1200", "2026-12-03"), today);
        assertThat(spend.getVoucherNo()).isEqualTo("PC-2");
        assertThatThrownBy(() -> cash.add(office, entry("payment", "4000", "2026-12-04"), today)).hasMessageContaining("only Rs 3800");
        assertThatThrownBy(() -> cash.add(office, entry("payment", "10", "2026-12-08"), today)).hasMessageContaining("future");

        PettyCashService.Book book = cash.book(office, LocalDate.of(2026, 12, 2), LocalDate.of(2026, 12, 7));
        assertThat(book.opening()).isEqualByComparingTo("5000");
        assertThat(book.payments()).isEqualByComparingTo("1200");
        assertThat(book.closing()).isEqualByComparingTo("3800");
        assertThat(book.balanceNow()).isEqualByComparingTo("3800");
        assertThat(book.rows()).hasSize(1);
        assertThat(book.rows().get(0).balance()).isEqualByComparingTo("3800");
    }

    @Test
    @DisplayName("an entry is voided with a reason and no void may leave the box in debit")
    void pettyCashVoid() {
        wireCashBox();
        PettyCashEntry in = cash.add(office, entry("receipt", "1000", "2026-12-01"), today);
        PettyCashEntry out = cash.add(office, entry("payment", "800", "2026-12-02"), today);
        assertThatThrownBy(() -> cash.voidEntry(office, in.getId(), "wrong")).hasMessageContaining("debit");
        assertThatThrownBy(() -> cash.voidEntry(office, out.getId(), " ")).hasMessageContaining("why");
        cash.voidEntry(office, out.getId(), "paid twice");
        assertThat(out.getStatus()).isEqualTo(PettyCashEntry.Status.VOID);
        cash.voidEntry(office, in.getId(), "wrong");
        assertThat(cash.book(office, LocalDate.of(2026, 12, 1), today).balanceNow()).isEqualByComparingTo("0");
    }

    // ── UPI QR, invoice PDF, targeted billing ────────────────────────────

    @Test
    @DisplayName("the UPI request names the society, the amount and the invoice, and draws as a PNG")
    void upiQr() {
        String uri = UpiQr.payload("green@okbank", "Green Acres RWA", new BigDecimal("1234.5"), "INV-10");
        assertThat(uri).isEqualTo("upi://pay?pa=green%40okbank&pn=Green%20Acres%20RWA&am=1234.50&cu=INR&tn=INV-10");
        byte[] png = UpiQr.png(uri, 220);
        assertThat(png).startsWith(new byte[]{(byte) 0x89, 'P', 'N', 'G'});
    }

    @Test
    @DisplayName("an invoice PDF is built with and without the society's branding and payment QR")
    void invoicePdf() {
        AppUser resident = FinanceTestUsers.user(1, "RESIDENT", 5);
        com.manacommunity.api.model.Invoice invoice = FinanceTestUsers.invoice(10, resident, 5, "5000", "UNPAID", today);
        ErpPdfGeneratorService generator = new ErpPdfGeneratorService();
        byte[] plain = generator.generateMaintenanceInvoicePdf(invoice, BigDecimal.ZERO);
        byte[] branded = generator.generateMaintenanceInvoicePdf(invoice, new BigDecimal("1500"),
                new ErpPdfGeneratorService.InvoiceBranding("Green Acres RWA", "1 Main Road", "29ABCDE1234F1Z5", "Pay by the due date.",
                        "green@okbank", true));
        assertThat(new String(plain, 0, 4, StandardCharsets.US_ASCII)).isEqualTo("%PDF");
        assertThat(new String(branded, 0, 4, StandardCharsets.US_ASCII)).isEqualTo("%PDF");
        assertThat(branded.length).isGreaterThan(plain.length + 1000);
    }

    @Test
    @DisplayName("a billing run can be limited by tower and resident type, case-insensitively")
    void targetedRun() {
        AppUser inA = mock(AppUser.class);
        when(inA.getTower()).thenReturn("A");
        when(inA.getOccupancyStatus()).thenReturn("Tenant");
        AppUser inB = mock(AppUser.class);
        when(inB.getTower()).thenReturn("B");
        when(inB.getOccupancyStatus()).thenReturn("Owner");

        assertThat(IdempotentBillingService.Target.ALL.limited()).isFalse();
        IdempotentBillingService.Target towerA = new IdempotentBillingService.Target(" a ", null);
        assertThat(towerA.limited()).isTrue();
        assertThat(towerA.includes(inA)).isTrue();
        assertThat(towerA.includes(inB)).isFalse();
        IdempotentBillingService.Target tenantsInA = new IdempotentBillingService.Target("A", "tenant");
        assertThat(tenantsInA.includes(inA)).isTrue();
        assertThat(new IdempotentBillingService.Target(null, "OWNER").includes(inA)).isFalse();
    }
}
