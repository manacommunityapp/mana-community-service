package com.manacommunity.api.finance.office;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.model.BillingRun;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.model.Invoice;
import com.manacommunity.api.finance.service.InvoiceSettlementService;
import com.manacommunity.api.finance.wallet.entity.CommunityResidentWallet;
import com.manacommunity.api.finance.wallet.repository.CommunityResidentWalletRepository;
import com.manacommunity.api.repository.InvoiceRepository;
import com.manacommunity.api.service.IdempotentBillingService;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BillingAutomationTest {

    RecurringBillingPlanRepository planRepo = mock(RecurringBillingPlanRepository.class);
    IdempotentBillingService billing = mock(IdempotentBillingService.class);
    RecurringBillingService plans = new RecurringBillingService(planRepo, billing);
    SocietyDepositRepository depositRepo = mock(SocietyDepositRepository.class);
    SocietyDepositService deposits = new SocietyDepositService(depositRepo);
    AppUser office;

    @BeforeEach
    void setUp() {
        office = mock(AppUser.class);
        when(office.hasRole("ACCOUNTANT")).thenReturn(true);
        when(office.getFullName()).thenReturn("Asha Accountant");
        Community community = Community.builder().id(5L).build();
        when(office.getCommunity()).thenReturn(community);
        when(planRepo.save(any(RecurringBillingPlan.class))).thenAnswer(i -> i.getArgument(0));
        when(depositRepo.save(any(SocietyDeposit.class))).thenAnswer(i -> i.getArgument(0));
    }

    RecurringBillingService.Input sheet(String reference, String tower) {
        return new RecurringBillingService.Input("Monthly maintenance", new BigDecimal("2.5"), BigDecimal.ZERO,
                new BigDecimal("300"), BigDecimal.ZERO, BigDecimal.ZERO, true, 15, 5, false, tower, null, reference);
    }

    @Test
    void aPlanNeedsACharge_aValidDay_andAReferenceWhenTargeted() {
        assertThatThrownBy(() -> plans.add(office, new RecurringBillingService.Input("x", null, null, null, null, null,
                false, 15, 5, false, null, null, null))).isInstanceOf(InvalidInputException.class).hasMessageContaining("charge");
        assertThatThrownBy(() -> plans.add(office, new RecurringBillingService.Input("x", BigDecimal.ONE, null, null, null, null,
                false, 15, 31, false, null, null, null))).isInstanceOf(InvalidInputException.class).hasMessageContaining("1 to 28");
        assertThatThrownBy(() -> plans.add(office, sheet(null, "Tower A")))
                .isInstanceOf(InvalidInputException.class).hasMessageContaining("reference");
        verify(planRepo, never()).save(any());
    }

    @Test
    void twoActivePlansCannotShareAReference() {
        RecurringBillingPlan existing = RecurringBillingPlan.builder().id(1L).communityId(5L).active(true).build();
        when(planRepo.findByCommunityIdOrderByIdAsc(5L)).thenReturn(List.of(existing));
        assertThatThrownBy(() -> plans.add(office, sheet(null, null)))
                .isInstanceOf(InvalidInputException.class).hasMessageContaining("no reference");
        assertThat(plans.add(office, sheet("Tower A levy", "Tower A")).getReference()).isEqualTo("Tower A levy");
    }

    @Test
    void aPlanIsDueOnItsDayOnceAMonth() {
        RecurringBillingPlan plan = RecurringBillingPlan.builder().billingDay(5).active(true).build();
        assertThat(RecurringBillingService.isDue(plan, LocalDate.of(2026, 12, 4))).isFalse();
        assertThat(RecurringBillingService.isDue(plan, LocalDate.of(2026, 12, 5))).isTrue();
        plan.setLastRunPeriod("2026-12");
        assertThat(RecurringBillingService.isDue(plan, LocalDate.of(2026, 12, 20))).isFalse();
        assertThat(RecurringBillingService.isDue(plan, LocalDate.of(2027, 1, 6))).isTrue();
        plan.setActive(false);
        assertThat(RecurringBillingService.isDue(plan, LocalDate.of(2027, 1, 6))).isFalse();
    }

    @Test
    void aCleanRunMarksTheMonthBilledAndAPartialOneIsRetried() {
        RecurringBillingPlan plan = plans.add(office, sheet(null, null));
        plan.setId(9L);
        when(planRepo.findById(9L)).thenReturn(Optional.of(plan));
        BillingRun partial = new BillingRun();
        partial.setProcessedFlats(40);
        partial.setFailedFlats(2);
        when(billing.startOrResumeBillingRun(eq(5L), eq(12), eq(2026), any(), any(), any(), any())).thenReturn(partial);

        plans.runNow(office, 9L, LocalDate.of(2026, 12, 5));
        assertThat(plan.getLastRunPeriod()).isNull();
        assertThat(plan.getLastRunNote()).contains("2 failed");

        BillingRun clean = new BillingRun();
        clean.setProcessedFlats(42);
        clean.setFailedFlats(0);
        when(billing.startOrResumeBillingRun(eq(5L), eq(12), eq(2026), any(), any(), any(), any())).thenReturn(clean);
        plans.runNow(office, 9L, LocalDate.of(2026, 12, 6));
        assertThat(plan.getLastRunPeriod()).isEqualTo("2026-12");
    }

    @Test
    void aFailedRunKeepsTheReasonAndDoesNotMarkTheMonth() {
        RecurringBillingPlan plan = plans.add(office, sheet(null, null));
        plan.setId(9L);
        when(planRepo.findById(9L)).thenReturn(Optional.of(plan));
        when(billing.startOrResumeBillingRun(anyLong(), anyInt(), anyInt(), any(), any(), any(), any()))
                .thenThrow(new IllegalStateException("Billing is unavailable"));
        assertThatThrownBy(() -> plans.runNow(office, 9L, LocalDate.of(2026, 12, 5))).isInstanceOf(IllegalStateException.class);
        assertThat(plan.getLastRunPeriod()).isNull();
        assertThat(plan.getLastRunNote()).contains("not billed");
    }

    @Test
    void aDepositIsRefundedOnceLessDeductions() {
        SocietyDeposit held = deposits.record(office, new SocietyDepositService.Input("B-204", null, "Ravi", "renovation",
                new BigDecimal("20000"), "2026-11-01", "UPI", "UTR1", null));
        held.setId(3L);
        assertThat(held.getKind()).isEqualTo("RENOVATION");
        when(depositRepo.findById(3L)).thenReturn(Optional.of(held));

        assertThatThrownBy(() -> deposits.refund(office, 3L, new SocietyDepositService.Refund(new BigDecimal("25000"), "x", null, null)))
                .isInstanceOf(InvalidInputException.class);
        assertThatThrownBy(() -> deposits.refund(office, 3L, new SocietyDepositService.Refund(new BigDecimal("500"), " ", null, null)))
                .isInstanceOf(InvalidInputException.class).hasMessageContaining("why");

        SocietyDeposit done = deposits.refund(office, 3L, new SocietyDepositService.Refund(new BigDecimal("1500"), "Damaged tile", null, "NEFT"));
        assertThat(done.getStatus()).isEqualTo(SocietyDeposit.Status.REFUNDED);
        assertThat(done.getRefundedAmount()).isEqualByComparingTo("18500");
        assertThatThrownBy(() -> deposits.refund(office, 3L, new SocietyDepositService.Refund(BigDecimal.ZERO, null, null, null)))
                .isInstanceOf(InvalidInputException.class).hasMessageContaining("already");
    }

    @Test
    void anotherCommunitysDepositCannotBeRefunded_andFutureDepositsAreRefused() {
        SocietyDeposit other = SocietyDeposit.builder().id(4L).communityId(99L).flatNumber("A-1")
                .amount(BigDecimal.TEN).receivedOn(LocalDate.now().minusDays(3)).kind("SECURITY").build();
        when(depositRepo.findById(4L)).thenReturn(Optional.of(other));
        assertThatThrownBy(() -> deposits.refund(office, 4L, new SocietyDepositService.Refund(null, null, null, null)))
                .hasMessageContaining("Deposit");
        assertThatThrownBy(() -> deposits.record(office, new SocietyDepositService.Input("A-1", null, null, null,
                BigDecimal.TEN, LocalDate.now().plusDays(2).toString(), null, null, null)))
                .isInstanceOf(InvalidInputException.class).hasMessageContaining("future");
    }

    @Test
    void theRegisterTotalsWhatIsHeldRefundedAndKeptBack() {
        SocietyDeposit a = SocietyDeposit.builder().communityId(5L).flatNumber("A-1").amount(new BigDecimal("10000"))
                .status(SocietyDeposit.Status.HELD).receivedOn(LocalDate.now()).kind("SECURITY").build();
        SocietyDeposit b = SocietyDeposit.builder().communityId(5L).flatNumber("A-2").amount(new BigDecimal("5000"))
                .status(SocietyDeposit.Status.REFUNDED).deductions(new BigDecimal("700")).refundedAmount(new BigDecimal("4300"))
                .receivedOn(LocalDate.now()).kind("SECURITY").build();
        when(depositRepo.findByCommunityIdOrderByReceivedOnDescIdDesc(5L)).thenReturn(List.of(a, b));
        SocietyDepositService.Register all = deposits.register(office, null);
        assertThat(all.held()).isEqualByComparingTo("10000");
        assertThat(all.refunded()).isEqualByComparingTo("4300");
        assertThat(all.withheld()).isEqualByComparingTo("700");
        assertThat(deposits.register(office, SocietyDeposit.Status.HELD).deposits()).containsExactly(a);
    }

    @Test
    void thePositionAddsDuesAdvanceAndDepositsPerFlat() {
        InvoiceRepository invoiceRepo = mock(InvoiceRepository.class);
        InvoiceSettlementService settlement = mock(InvoiceSettlementService.class);
        CommunityResidentWalletRepository wallets = mock(CommunityResidentWalletRepository.class);
        PositionReportService report = new PositionReportService(invoiceRepo, settlement, wallets, depositRepo);

        AppUser resident = mock(AppUser.class);
        when(resident.getId()).thenReturn(20L);
        when(resident.getFlatNo()).thenReturn("A-1");
        Invoice unpaid = new Invoice();
        unpaid.setId(1L);
        unpaid.setResident(resident);
        unpaid.setStatus("UNPAID");
        when(invoiceRepo.findByCommunityId(5L)).thenReturn(new ArrayList<>(List.of(unpaid)));
        when(settlement.paidFor(any())).thenReturn(Map.of(1L, BigDecimal.ZERO));
        unpaid.setTotalAmount(new BigDecimal("3000"));

        CommunityResidentWallet wallet = new CommunityResidentWallet();
        wallet.setResidentId(20L);
        wallet.setBalance(new BigDecimal("1000"));
        when(wallets.findByCommunityIdAndBalanceGreaterThanOrderByBalanceDesc(5L, BigDecimal.ZERO)).thenReturn(List.of(wallet));
        when(depositRepo.findByCommunityIdAndStatus(5L, SocietyDeposit.Status.HELD)).thenReturn(List.of(
                SocietyDeposit.builder().flatNumber("a-1").amount(new BigDecimal("20000")).build(),
                SocietyDeposit.builder().flatNumber("B-7").amount(new BigDecimal("8000")).build()));

        PositionReportService.Position position = report.position(office);
        assertThat(position.rows()).hasSize(2);
        PositionReportService.Row a1 = position.rows().get(0);
        assertThat(a1.dues()).isEqualByComparingTo("3000");
        assertThat(a1.advance()).isEqualByComparingTo("1000");
        assertThat(a1.depositsHeld()).isEqualByComparingTo("20000");
        assertThat(a1.net()).isEqualByComparingTo("2000");
        assertThat(position.totalDeposits()).isEqualByComparingTo("28000");
    }
}
