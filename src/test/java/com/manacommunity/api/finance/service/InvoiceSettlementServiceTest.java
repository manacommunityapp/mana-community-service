package com.manacommunity.api.finance.service;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.model.Invoice;
import com.manacommunity.api.payments.entity.PaymentOrder;
import com.manacommunity.api.payments.exception.PaymentVerificationException;
import com.manacommunity.api.payments.model.PaymentGateway;
import com.manacommunity.api.payments.model.PaymentOrderStatus;
import com.manacommunity.api.payments.model.PaymentReferenceType;
import com.manacommunity.api.payments.repository.PaymentOrderRepository;
import com.manacommunity.api.repository.InvoiceRepository;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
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
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class InvoiceSettlementServiceTest {

    private final InvoiceRepository invoices = mock(InvoiceRepository.class);
    private final PaymentOrderRepository orders = mock(PaymentOrderRepository.class);
    private final InvoiceSettlementService service = new InvoiceSettlementService(invoices, orders);
    private final List<PaymentOrder> ledger = new ArrayList<>();

    @BeforeEach
    void setUp() {
        when(orders.findByReferenceTypeAndReferenceId(PaymentReferenceType.MAINTENANCE_BILL, 5L)).thenReturn(ledger);
        when(orders.save(any())).thenAnswer(call -> {
            PaymentOrder order = call.getArgument(0);
            if (!ledger.contains(order)) {
                ledger.add(order);
            }
            return order;
        });
    }

    private static Invoice invoice(long id, String total, LocalDate due) {
        Community community = mock(Community.class);
        when(community.getId()).thenReturn(1L);
        AppUser resident = mock(AppUser.class);
        when(resident.getId()).thenReturn(7L);
        return Invoice.builder().id(id).community(community).resident(resident)
                .totalAmount(new BigDecimal(total)).status("UNPAID").dueDate(due).build();
    }

    @Test
    @DisplayName("part payments leave the invoice PARTIAL until they add up to the total")
    void partThenFull() {
        Invoice invoice = invoice(5, "1000.00", LocalDate.now());

        service.record(invoice, new BigDecimal("400.00"), PaymentGateway.MANUAL, 7L);
        assertThat(invoice.getStatus()).isEqualTo("PARTIAL");
        assertThat(service.outstanding(invoice)).isEqualByComparingTo("600.00");
        assertThatThrownBy(() -> service.payable(invoice, new BigDecimal("600.01")))
                .isInstanceOf(InvalidInputException.class);

        service.record(invoice, service.payable(invoice, null), PaymentGateway.MANUAL, 7L);
        assertThat(invoice.getStatus()).isEqualTo("PAID");
    }

    @Test
    @DisplayName("a gateway order books only its own amount, on its own invoice, once")
    void gatewayOrderIsBound() {
        Invoice invoice = invoice(5, "1000.00", LocalDate.now());
        PaymentOrder order = service.open(invoice, new BigDecimal("100.00"), "order_abc", 7L);
        when(orders.findByGatewayAndGatewayOrderId(PaymentGateway.RAZORPAY, "order_abc")).thenReturn(Optional.of(order));

        assertThatThrownBy(() -> service.pendingOrder(invoice(6, "9000.00", LocalDate.now()), "order_abc"))
                .isInstanceOf(PaymentVerificationException.class);
        assertThat(service.confirm(invoice, service.pendingOrder(invoice, "order_abc"), "pay_1"))
                .isEqualByComparingTo("100.00");
        assertThat(invoice.getStatus()).isEqualTo("PARTIAL");
        assertThat(service.confirm(invoice, order, "pay_1")).isEqualByComparingTo("0");

        PaymentOrder second = service.open(invoice, new BigDecimal("100.00"), "order_def", 7L);
        when(orders.existsByGatewayPaymentIdAndStatus("pay_1", PaymentOrderStatus.SUCCESS)).thenReturn(true);
        assertThatThrownBy(() -> service.confirm(invoice, second, "pay_1"))
                .isInstanceOf(PaymentVerificationException.class);
    }

    @Test
    @DisplayName("arrears are aged by due date and net of part payments")
    void arrearsAreAged() {
        LocalDate today = LocalDate.of(2026, 12, 5);
        Invoice old = invoice(1, "1000.00", today.minusDays(120));
        Invoice recent = invoice(2, "500.00", today.minusDays(10));
        Invoice upcoming = invoice(3, "300.00", today.plusDays(5));

        ArrearsReport.Report report = ArrearsReport.of(List.of(old, recent, upcoming),
                Map.of(1L, new BigDecimal("250.00")), today);

        assertThat(report.totalOutstanding()).isEqualByComparingTo("1550.00");
        assertThat(report.totalOverdue()).isEqualByComparingTo("1250.00");
        assertThat(report.rows().get(0).over90Days()).isEqualByComparingTo("750.00");
        assertThat(report.rows().get(0).days1To30()).isEqualByComparingTo("500.00");
    }

    @Test
    @DisplayName("an invoice carries what is still unpaid on earlier ones only")
    void arrearsBeforeAnInvoice() {
        Invoice older = invoice(1, "1000.00", LocalDate.now());
        Invoice current = invoice(2, "500.00", LocalDate.now());
        Invoice newer = invoice(3, "300.00", LocalDate.now());
        older.setGeneratedAt(java.time.LocalDateTime.of(2026, 9, 1, 0, 0));
        current.setGeneratedAt(java.time.LocalDateTime.of(2026, 10, 1, 0, 0));
        newer.setGeneratedAt(java.time.LocalDateTime.of(2026, 11, 1, 0, 0));
        older.setCommunity(null);

        assertThat(ArrearsReport.before(current, List.of(older, current, newer), Map.of(1L, new BigDecimal("400"))))
                .isEqualByComparingTo("600");
    }

    @Test
    @DisplayName("every booked payment tells the resident what was received and what is still due")
    void receiptNoticeFollowsEachPayment() {
        PaymentReceiptNotifier notifier = mock(PaymentReceiptNotifier.class);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "receipts", notifier);
        Invoice bill = invoice(5, "1000.00", LocalDate.now().plusDays(5));
        when(invoices.lockForSettlement(5L)).thenReturn(Optional.of(bill));

        service.record(bill, new BigDecimal("400.00"), PaymentGateway.MANUAL, 7L);
        org.mockito.Mockito.verify(notifier).received(bill, new BigDecimal("400.00"), new BigDecimal("600.00"), new BigDecimal("400.00"), "MANUAL");

        service.record(bill, new BigDecimal("600.00"), PaymentGateway.MANUAL, 7L);
        org.mockito.Mockito.verify(notifier).received(bill, new BigDecimal("600.00"), new BigDecimal("0.00"), new BigDecimal("1000.00"), "MANUAL");
    }

    @Test
    @DisplayName("a notice that cannot be sent never undoes the payment")
    void failedNoticeIsHarmless() {
        PaymentReceiptNotifier notifier = new PaymentReceiptNotifier(mock(com.manacommunity.api.notification.orchestrator.UnifiedNotificationService.class));
        Invoice bill = invoice(5, "1000.00", LocalDate.now().plusDays(5));
        org.mockito.Mockito.doThrow(new IllegalStateException("push down")).when(
                (com.manacommunity.api.notification.orchestrator.UnifiedNotificationService) org.springframework.test.util.ReflectionTestUtils.getField(notifier, "notifications"))
                .orchestrate(any());
        notifier.received(bill, new BigDecimal("100"), new BigDecimal("900"));
    }
}
