package com.manacommunity.api.finance.office;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.finance.service.InvoiceSettlementService;
import com.manacommunity.api.model.Invoice;
import com.manacommunity.api.payments.model.PaymentGateway;
import com.manacommunity.api.repository.InvoiceRepository;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OfflinePaymentServiceTest {

    private final OfflinePaymentClaimRepository claims = mock(OfflinePaymentClaimRepository.class);
    private final InvoiceRepository invoices = mock(InvoiceRepository.class);
    private final InvoiceSettlementService settlement = mock(InvoiceSettlementService.class);
    private final OfflinePaymentService service = new OfflinePaymentService(claims, invoices, settlement);
    private final LocalDate today = LocalDate.of(2026, 12, 7);
    private final AppUser resident = FinanceTestUsers.user(1, "RESIDENT", 5);
    private final AppUser office = FinanceTestUsers.user(2, "TREASURER", 5);
    private final Invoice invoice = FinanceTestUsers.invoice(10, resident, 5, "5000", "UNPAID", today.minusDays(3));

    OfflinePaymentServiceTest() {
        when(invoices.findByIdAndCommunityId(10L, 5L)).thenReturn(Optional.of(invoice));
        when(settlement.outstanding(invoice)).thenReturn(new BigDecimal("5000"));
        when(claims.save(any())).thenAnswer(call -> call.getArgument(0));
    }

    private OfflinePaymentService.Submission cheque(String amount) {
        return new OfflinePaymentService.Submission(10L, "cheque", new BigDecimal(amount), "000123", today.toString(),
                "https://files.example/proof.jpg", "left at office");
    }

    @Test
    @DisplayName("a resident reports a cheque; it waits for the office and books nothing yet")
    void submitWaits() {
        OfflinePaymentClaim claim = service.submit(resident, cheque("2000"), today);
        assertThat(claim.getStatus()).isEqualTo(OfflinePaymentClaim.Status.PENDING);
        assertThat(claim.getMode()).isEqualTo("CHEQUE");
        assertThat(claim.getFlatNumber()).isEqualTo("A-1");
        verify(settlement, org.mockito.Mockito.never()).record(any(), any(), any(), any());
    }

    @Test
    @DisplayName("refused: someone else's invoice, no reference, too much money, future date, odd proof link")
    void submitRefusals() {
        AppUser neighbour = FinanceTestUsers.user(3, "RESIDENT", 5);
        assertThatThrownBy(() -> service.submit(neighbour, cheque("100"), today)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.submit(resident, new OfflinePaymentService.Submission(10L, "EFT", new BigDecimal("100"), " ",
                today.toString(), null, null), today)).hasMessageContaining("reference");
        assertThatThrownBy(() -> service.submit(resident, cheque("5000.01"), today)).hasMessageContaining("Only Rs");
        assertThatThrownBy(() -> service.submit(resident, new OfflinePaymentService.Submission(10L, "CASH", new BigDecimal("100"),
                null, today.plusDays(1).toString(), null, null), today)).hasMessageContaining("future");
        assertThatThrownBy(() -> service.submit(resident, new OfflinePaymentService.Submission(10L, "CASH", new BigDecimal("100"),
                null, today.toString(), "javascript:alert(1)", null), today)).hasMessageContaining("uploaded file");
        assertThatThrownBy(() -> service.submit(resident, new OfflinePaymentService.Submission(10L, "BARTER", new BigDecimal("100"),
                null, today.toString(), null, null), today)).isInstanceOf(InvalidInputException.class);
    }

    @Test
    @DisplayName("payments already waiting count against what the invoice still owes")
    void pendingClaimsCount() {
        OfflinePaymentClaim waiting = OfflinePaymentClaim.builder().amount(new BigDecimal("4000")).build();
        when(claims.findByInvoiceIdAndStatus(10L, OfflinePaymentClaim.Status.PENDING)).thenReturn(List.of(waiting));
        assertThatThrownBy(() -> service.submit(resident, cheque("1500"), today)).hasMessageContaining("Only Rs 1000");
        assertThat(service.submit(resident, cheque("1000"), today).getAmount()).isEqualByComparingTo("1000");
    }

    @Test
    @DisplayName("verifying books the payment against the invoice; a resident cannot verify")
    void verifyBooks() {
        OfflinePaymentClaim claim = OfflinePaymentClaim.builder().id(7L).communityId(5L).invoiceId(10L).residentId(1L)
                .amount(new BigDecimal("2000")).status(OfflinePaymentClaim.Status.PENDING).build();
        when(claims.findById(7L)).thenReturn(Optional.of(claim));

        assertThatThrownBy(() -> service.decide(resident, 7L, true, null)).isInstanceOf(UnauthorizedActionException.class);
        OfflinePaymentClaim done = service.decide(office, 7L, true, "seen in the bank");
        assertThat(done.getStatus()).isEqualTo(OfflinePaymentClaim.Status.VERIFIED);
        assertThat(done.getDecidedBy()).isEqualTo("treasurer2");
        verify(settlement).record(eq(invoice), eq(new BigDecimal("2000")), eq(PaymentGateway.MANUAL), eq(1L));
        assertThatThrownBy(() -> service.decide(office, 7L, true, null)).hasMessageContaining("already verified");
    }

    @Test
    @DisplayName("rejecting needs a reason and books nothing; a claim larger than the balance now cannot be verified")
    void rejectAndStale() {
        OfflinePaymentClaim claim = OfflinePaymentClaim.builder().id(8L).communityId(5L).invoiceId(10L).residentId(1L)
                .amount(new BigDecimal("2000")).status(OfflinePaymentClaim.Status.PENDING).build();
        when(claims.findById(8L)).thenReturn(Optional.of(claim));
        assertThatThrownBy(() -> service.decide(office, 8L, false, " ")).hasMessageContaining("why");
        when(settlement.outstanding(invoice)).thenReturn(new BigDecimal("500"));
        assertThatThrownBy(() -> service.decide(office, 8L, true, null)).hasMessageContaining("owes less");
        assertThat(service.decide(office, 8L, false, "no such cheque").getStatus()).isEqualTo(OfflinePaymentClaim.Status.REJECTED);
        verify(settlement, org.mockito.Mockito.never()).record(any(), any(), any(), any());
    }
}
