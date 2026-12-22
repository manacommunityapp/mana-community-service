package com.manacommunity.api.finance;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.finance.dto.PaySocietyVendorBillDto;
import com.manacommunity.api.finance.dto.RecordInvoicePaymentDto;
import com.manacommunity.api.finance.entity.FinanceInvoice;
import com.manacommunity.api.finance.entity.SocietyExpense;
import com.manacommunity.api.finance.entity.SocietyVendorBill;
import com.manacommunity.api.finance.repository.*;
import com.manacommunity.api.finance.service.FinanceRoles;
import com.manacommunity.api.finance.service.SocietyFinanceService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Society money: who may move it, in which society, in what order, and how much. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class FinanceMoneyChecksTest {

    private static final long SOCIETY = 5L;

    @Mock SocietyExpenseRepository expenses;
    @Mock SocietyVendorBillRepository bills;
    @Mock FinanceInvoiceRepository invoices;
    @Mock ChartOfAccountRepository accounts;
    @Mock GeneralLedgerEntryRepository ledger;

    private SocietyFinanceService service;
    private final AppUser maker = AppUser.builder().id(1L).fullName("Asha Maker").build();
    private final AppUser checker = AppUser.builder().id(2L).fullName("Ravi Checker").build();
    private final AppUser treasurer = AppUser.builder().id(3L).fullName("Tara Treasurer").build();

    @BeforeEach
    void setUp() {
        service = new SocietyFinanceService(expenses, bills, invoices, accounts, ledger);
        when(bills.save(any())).thenAnswer(i -> i.getArgument(0));
        when(invoices.save(any())).thenAnswer(i -> i.getArgument(0));
        when(expenses.save(any())).thenAnswer(i -> i.getArgument(0));
    }

    private static UserPrincipal as(String role) {
        UserPrincipal principal = mock(UserPrincipal.class);
        doReturn(List.of(new SimpleGrantedAuthority("ROLE_" + role))).when(principal).getAuthorities();
        return principal;
    }

    private SocietyVendorBill bill(SocietyVendorBill.BillStatus status, Long createdBy) {
        SocietyVendorBill bill = SocietyVendorBill.builder().id(71L).communityId(SOCIETY).billNumber("VB-71")
                .netPayable(new BigDecimal("2500.00")).paidAmount(BigDecimal.ZERO).balanceDue(new BigDecimal("2500.00"))
                .status(status).createdByUserId(createdBy).createdByName("Asha Maker").build();
        when(bills.findById(71L)).thenReturn(Optional.of(bill));
        return bill;
    }

    private static PaySocietyVendorBillDto pay(String amount, String utr) {
        PaySocietyVendorBillDto dto = new PaySocietyVendorBillDto();
        dto.setAmount(new BigDecimal(amount));
        dto.setPaymentMethod("NEFT");
        dto.setUtrReference(utr);
        return dto;
    }

    // ── Roles ───────────────────────────────────────────────────────────────

    @Test
    void viewOnlyRolesCannotRecordOrPay() {
        for (String role : List.of("READONLY_ADMIN", "FACILITY_MANAGER", "STAFF", "RESIDENT")) {
            assertThatThrownBy(() -> FinanceRoles.requireRecorder(as(role))).isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> FinanceRoles.requireApprover(as(role))).isInstanceOf(AccessDeniedException.class);
        }
        assertThatCode(() -> FinanceRoles.requireRecorder(as("ACCOUNTANT"))).doesNotThrowAnyException();
        assertThatThrownBy(() -> FinanceRoles.requireApprover(as("ACCOUNTANT"))).isInstanceOf(AccessDeniedException.class);
        assertThatCode(() -> FinanceRoles.requireApprover(as("TREASURER"))).doesNotThrowAnyException();
    }

    // ── Vendor bills ────────────────────────────────────────────────────────

    @Test
    void anotherSocietysBillIsNotFound() {
        bill(SocietyVendorBill.BillStatus.RECEIVED, 1L);
        assertThatThrownBy(() -> service.approveVendorBill(71L, null, treasurer, 99L)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.payVendorBill(71L, pay("10", null), 99L)).isInstanceOf(ResourceNotFoundException.class);
        verify(ledger, never()).save(any());
    }

    @Test
    void whoeverRecordedABillCannotApproveIt() {
        SocietyVendorBill b = bill(SocietyVendorBill.BillStatus.RECEIVED, 1L);
        assertThatThrownBy(() -> service.approveVendorBill(71L, null, maker, SOCIETY)).isInstanceOf(InvalidInputException.class);

        service.approveVendorBill(71L, "ok", treasurer, SOCIETY);
        assertThat(b.getStatus()).isEqualTo(SocietyVendorBill.BillStatus.APPROVED);
        assertThat(b.getApprovedByUserId()).isEqualTo(3L);
        assertThatThrownBy(() -> service.approveVendorBill(71L, null, checker, SOCIETY)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void anUnapprovedBillCannotBePaid() {
        bill(SocietyVendorBill.BillStatus.RECEIVED, 1L);
        assertThatThrownBy(() -> service.payVendorBill(71L, pay("100", null), SOCIETY)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aBillCannotBeOverpaidAndEachPartPaymentReachesTheLedger() {
        SocietyVendorBill b = bill(SocietyVendorBill.BillStatus.APPROVED, 1L);
        assertThatThrownBy(() -> service.payVendorBill(71L, pay("2500.01", null), SOCIETY)).isInstanceOf(InvalidInputException.class);
        assertThatThrownBy(() -> service.payVendorBill(71L, pay("0", null), SOCIETY)).isInstanceOf(InvalidInputException.class);

        service.payVendorBill(71L, pay("1000.00", "UTR1"), SOCIETY);
        assertThat(b.getStatus()).isEqualTo(SocietyVendorBill.BillStatus.PARTIALLY_PAID);
        service.payVendorBill(71L, pay("1500.00", "UTR2"), SOCIETY);
        assertThat(b.getStatus()).isEqualTo(SocietyVendorBill.BillStatus.PAID);
        assertThat(b.getBalanceDue()).isEqualByComparingTo("0");

        // Two payments, a debit and a credit each.
        verify(ledger, times(4)).save(any());
        assertThatThrownBy(() -> service.payVendorBill(71L, pay("1", null), SOCIETY)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void theSamePaymentReferenceIsNotRecordedTwice() {
        bill(SocietyVendorBill.BillStatus.APPROVED, 1L);
        service.payVendorBill(71L, pay("500", "UTR9"), SOCIETY);
        assertThatThrownBy(() -> service.payVendorBill(71L, pay("500", "utr9"), SOCIETY)).isInstanceOf(IllegalStateException.class);
    }

    // ── Invoices ────────────────────────────────────────────────────────────

    @Test
    void aPartPaymentDoesNotMarkTheInvoicePaid() {
        FinanceInvoice invoice = FinanceInvoice.builder().id(81L).communityId(SOCIETY).code("INV/081")
                .grandTotal(new BigDecimal("1500.00")).status("Sent").build();
        when(invoices.findByIdAndCommunityId(81L, SOCIETY)).thenReturn(Optional.of(invoice));
        RecordInvoicePaymentDto dto = new RecordInvoicePaymentDto();
        dto.setInvoiceId(81L);

        dto.setAmount(new BigDecimal("1"));
        service.recordInvoicePayment(SOCIETY, dto);
        assertThat(invoice.getStatus()).isEqualTo("Sent");
        assertThat(invoice.getPaidAmount()).isEqualByComparingTo("1");

        dto.setAmount(new BigDecimal("1500"));
        assertThatThrownBy(() -> service.recordInvoicePayment(SOCIETY, dto)).isInstanceOf(InvalidInputException.class);

        dto.setAmount(new BigDecimal("1499.00"));
        service.recordInvoicePayment(SOCIETY, dto);
        assertThat(invoice.getStatus()).isEqualTo("Paid");
        verify(ledger, times(4)).save(any());

        assertThatThrownBy(() -> service.recordInvoicePayment(SOCIETY, dto)).isInstanceOf(IllegalStateException.class);
    }

    // ── Expenses ────────────────────────────────────────────────────────────

    @Test
    void anExpenseGoesThroughThreeDifferentPeopleInOrder() {
        SocietyExpense exp = SocietyExpense.builder().id(61L).communityId(SOCIETY).amount(new BigDecimal("800"))
                .category("REPAIRS").status(SocietyExpense.ApprovalStatus.PENDING_CHECKER).makerUserId(1L).build();
        when(expenses.findById(61L)).thenReturn(Optional.of(exp));

        assertThatThrownBy(() -> service.approveExpense(61L, null, treasurer, SOCIETY, false)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> service.disburseExpense(61L, "UTR", "NEFT", SOCIETY, false)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> service.verifyExpense(61L, null, maker, SOCIETY, false)).isInstanceOf(InvalidInputException.class);

        service.verifyExpense(61L, null, checker, SOCIETY, false);
        assertThatThrownBy(() -> service.approveExpense(61L, null, checker, SOCIETY, false)).isInstanceOf(InvalidInputException.class);
        assertThatThrownBy(() -> service.approveExpense(61L, null, maker, SOCIETY, false)).isInstanceOf(InvalidInputException.class);

        service.approveExpense(61L, null, treasurer, SOCIETY, false);
        service.disburseExpense(61L, "UTR", "NEFT", SOCIETY, false);
        assertThat(exp.getStatus()).isEqualTo(SocietyExpense.ApprovalStatus.PAID);
    }
}
