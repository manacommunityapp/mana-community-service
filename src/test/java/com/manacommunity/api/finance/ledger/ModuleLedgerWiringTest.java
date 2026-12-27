package com.manacommunity.api.finance.ledger;

import com.manacommunity.api.billing.event.InvoiceIssuedEvent;
import com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand;
import com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand.PostingType;
import com.manacommunity.api.cfbos.accounting.engine.AccountingEngine;
import com.manacommunity.api.cfbos.accounting.engine.CanonicalLedgerPostingService;
import com.manacommunity.api.cfbos.accounting.event.FinancialPostingEvent;
import com.manacommunity.api.cfbos.accounting.repository.AccountRepository;
import com.manacommunity.api.cfbos.shared.enums.SourceModule;
import com.manacommunity.api.events.dto.EventExpenseRequest;
import com.manacommunity.api.events.dto.EventInvoiceRequest;
import com.manacommunity.api.events.entity.EventCommunity;
import com.manacommunity.api.events.entity.EventExpense;
import com.manacommunity.api.events.entity.EventInvoice;
import com.manacommunity.api.events.repository.EventCommunityRepository;
import com.manacommunity.api.events.repository.EventExpenseRepository;
import com.manacommunity.api.events.repository.EventInvoiceRepository;
import com.manacommunity.api.events.service.EventExpenseService;
import com.manacommunity.api.events.service.EventInvoiceService;
import com.manacommunity.api.finance.dto.FinanceBusinessExpenseDto;
import com.manacommunity.api.finance.entity.FinanceBusinessExpense;
import com.manacommunity.api.finance.repository.FinanceBusinessExpenseRepository;
import com.manacommunity.api.finance.service.FinanceBusinessExpenseService;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.payments.entity.PaymentOrder;
import com.manacommunity.api.payments.model.PaymentGateway;
import com.manacommunity.api.payments.model.PaymentOrderStatus;
import com.manacommunity.api.payments.model.PaymentReferenceType;
import com.manacommunity.api.payments.repository.PaymentOrderRepository;
import com.manacommunity.api.transactioncore.event.GatewayPaymentCapturedEvent;
import com.manacommunity.api.transactioncore.listener.PaymentLedgerPostingListener;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("Module Ledger Wiring")
class ModuleLedgerWiringTest {

    @Test
    @DisplayName("PaymentLedgerPostingListener routes PaymentOrder through CanonicalLedgerPostingService with communityId and SourceModule")
    void paymentListenerRoutesViaCanonicalService() {
        AccountingEngine engine = mock(AccountingEngine.class);
        AccountRepository accounts = mock(AccountRepository.class);
        PaymentOrderRepository orderRepo = mock(PaymentOrderRepository.class);
        CanonicalLedgerPostingService canonical = mock(CanonicalLedgerPostingService.class);

        PaymentLedgerPostingListener listener = new PaymentLedgerPostingListener(engine, accounts, orderRepo);
        ReflectionTestUtils.setField(listener, "canonicalPostingService", canonical);

        PaymentOrder order = PaymentOrder.builder()
                .id(15L)
                .communityId(4L)
                .gateway(PaymentGateway.CASHFREE)
                .gatewayOrderId("CF-15")
                .referenceType(PaymentReferenceType.EVENT_REGISTRATION)
                .referenceId(88L)
                .amount(new BigDecimal("500.00"))
                .convenienceFeeAmount(new BigDecimal("10.00"))
                .status(PaymentOrderStatus.SUCCESS)
                .build();
        when(orderRepo.findById(15L)).thenReturn(Optional.of(order));

        GatewayPaymentCapturedEvent event = new GatewayPaymentCapturedEvent(
                GatewayPaymentCapturedEvent.Gateway.CASHFREE,
                "CF-15", "PAY-15", new BigDecimal("510.00"), "INR", "Event ticket", 15L);

        listener.onPaymentCaptured(event);

        ArgumentCaptor<FinancialPostingCommand> captor = ArgumentCaptor.forClass(FinancialPostingCommand.class);
        verify(canonical).postOrSkipIfUninitialized(captor.capture());
        FinancialPostingCommand cmd = captor.getValue();
        assertThat(cmd.getCommunityId()).isEqualTo(4L);
        assertThat(cmd.getSourceModule()).isEqualTo(SourceModule.EVENTS);
        assertThat(cmd.getBaseAmount()).isEqualByComparingTo("500.00");
        assertThat(cmd.getFeeAmount()).isEqualByComparingTo("10.00");
        assertThat(cmd.isClearReceivable()).isFalse();
    }

    @Test
    @DisplayName("InvoiceLedgerListener mirrors invoice issuance to CanonicalLedgerPostingService")
    void invoiceLedgerListenerMirrorsToCanonical() {
        GeneralLedgerEntryService glService = mock(GeneralLedgerEntryService.class);
        CanonicalLedgerPostingService canonical = mock(CanonicalLedgerPostingService.class);

        InvoiceLedgerListener listener = new InvoiceLedgerListener(glService);
        ReflectionTestUtils.setField(listener, "canonicalPostingService", canonical);

        listener.onInvoiceIssued(new InvoiceIssuedEvent(
                101L, 5L, 20L, new BigDecimal("2500.00"), "INV/101", LocalDate.of(2026, 12, 15)));

        verify(glService).postDoubleEntry(eq(5L), eq("1100"), eq("3100"),
                eq(new BigDecimal("2500.00")), any(), eq("INVOICE"), eq("101"), any());

        ArgumentCaptor<FinancialPostingCommand> captor = ArgumentCaptor.forClass(FinancialPostingCommand.class);
        verify(canonical).postOrSkipIfUninitialized(captor.capture());
        assertThat(captor.getValue().getSourceModule()).isEqualTo(SourceModule.BILLING);
        assertThat(captor.getValue().getPostingType()).isEqualTo(PostingType.RECEIVABLE_INVOICE_ISSUED);
        assertThat(captor.getValue().getCommunityId()).isEqualTo(5L);
    }

    @Test
    @DisplayName("EventInvoiceService publishes PAYABLE_INVOICE_ISSUED and PAYABLE_INVOICE_PAID when PAID")
    void eventInvoicePublishesPostingEvents() {
        EventInvoiceRepository invoiceRepo = mock(EventInvoiceRepository.class);
        EventCommunityRepository eventRepo = mock(EventCommunityRepository.class);
        ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);

        EventInvoiceService service = new EventInvoiceService(invoiceRepo, eventRepo);
        ReflectionTestUtils.setField(service, "eventPublisher", publisher);

        Community community = Community.builder().id(8L).build();
        EventCommunity event = EventCommunity.builder().id(12L).title("Diwali Fest").community(community).build();
        when(eventRepo.findById(12L)).thenReturn(Optional.of(event));
        when(invoiceRepo.save(any(EventInvoice.class))).thenAnswer(inv -> {
            EventInvoice e = inv.getArgument(0);
            e.setId(77L);
            return e;
        });

        EventInvoiceRequest req = new EventInvoiceRequest();
        req.setEventId(12L);
        req.setVendorName("Stage Pro");
        req.setInvoiceNumber("EV-77");
        req.setAmount(new BigDecimal("1000.00"));
        req.setTaxAmount(new BigDecimal("180.00"));
        req.setTotalAmount(new BigDecimal("1180.00"));
        req.setStatus("PAID");

        service.create(req, new AppUser(), community);

        ArgumentCaptor<FinancialPostingEvent> captor = ArgumentCaptor.forClass(FinancialPostingEvent.class);
        verify(publisher, times(2)).publishEvent(captor.capture());
        List<FinancialPostingEvent> posted = captor.getAllValues();
        assertThat(posted.get(0).command().getPostingType()).isEqualTo(PostingType.PAYABLE_INVOICE_ISSUED);
        assertThat(posted.get(0).command().getSourceModule()).isEqualTo(SourceModule.EVENTS);
        assertThat(posted.get(0).command().getBaseAmount()).isEqualByComparingTo("1000.00");
        assertThat(posted.get(0).command().getTaxAmount()).isEqualByComparingTo("180.00");
        assertThat(posted.get(1).command().getPostingType()).isEqualTo(PostingType.PAYABLE_INVOICE_PAID);
        assertThat(posted.get(1).command().getBaseAmount()).isEqualByComparingTo("1180.00");
    }

    @Test
    @DisplayName("EventExpenseService only publishes ledger postings for APPROVED or PAID expenses")
    void eventExpensePublishesOnlyApprovedOrPaid() {
        EventExpenseRepository expenseRepo = mock(EventExpenseRepository.class);
        EventCommunityRepository eventRepo = mock(EventCommunityRepository.class);
        ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);

        EventExpenseService service = new EventExpenseService(expenseRepo, eventRepo);
        ReflectionTestUtils.setField(service, "eventPublisher", publisher);

        Community community = Community.builder().id(8L).build();
        EventCommunity event = EventCommunity.builder().id(12L).title("Diwali Fest").community(community).build();
        when(eventRepo.findById(12L)).thenReturn(Optional.of(event));
        when(expenseRepo.save(any(EventExpense.class))).thenAnswer(inv -> {
            EventExpense e = inv.getArgument(0);
            if (e.getId() == null) e.setId(33L);
            return e;
        });

        EventExpenseRequest pendingReq = new EventExpenseRequest();
        pendingReq.setEventId(12L);
        pendingReq.setDescription("Lights");
        pendingReq.setAmount(450.0);
        pendingReq.setStatus("PENDING");
        service.create(pendingReq, new AppUser(), community);
        verify(publisher, never()).publishEvent(any());

        EventExpense existing = EventExpense.builder()
                .id(33L).event(event).community(community).description("Lights").amount(450.0)
                .expenseStatus(EventExpense.ExpenseStatus.PENDING).build();
        when(expenseRepo.findById(33L)).thenReturn(Optional.of(existing));

        EventExpenseRequest approveReq = new EventExpenseRequest();
        approveReq.setEventId(12L);
        approveReq.setDescription("Lights");
        approveReq.setAmount(450.0);
        approveReq.setStatus("APPROVED");
        service.update(33L, approveReq);

        ArgumentCaptor<FinancialPostingEvent> captor = ArgumentCaptor.forClass(FinancialPostingEvent.class);
        verify(publisher, times(1)).publishEvent(captor.capture());
        assertThat(captor.getValue().command().getPostingType()).isEqualTo(PostingType.EXPENSE_INCURRED);
        assertThat(captor.getValue().command().getSourceModule()).isEqualTo(SourceModule.EVENTS);
    }

    @Test
    @DisplayName("FinanceBusinessExpenseService publishes EXPENSE_INCURRED and EXPENSE_PAID on Paid creation")
    void financeBusinessExpensePublishesPostingEvents() {
        FinanceBusinessExpenseRepository repo = mock(FinanceBusinessExpenseRepository.class);
        ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);

        FinanceBusinessExpenseService service = new FinanceBusinessExpenseService(repo, mock(com.manacommunity.api.cfbos.approval.service.ApprovalWorkflowService.class));
        ReflectionTestUtils.setField(service, "eventPublisher", publisher);

        when(repo.save(any(FinanceBusinessExpense.class))).thenAnswer(inv -> {
            FinanceBusinessExpense e = inv.getArgument(0);
            e.setId(5L);
            return e;
        });

        FinanceBusinessExpenseDto dto = FinanceBusinessExpenseDto.builder()
                .status("Paid")
                .vendorName("Acme Electricals")
                .docDate(LocalDate.of(2026, 12, 8))
                .tax(new BigDecimal("90.00"))
                .grandTotal(new BigDecimal("590.00"))
                .build();

        service.create(dto, 6L, com.manacommunity.api.support.TestDataBuilder.adminUser());

        ArgumentCaptor<FinancialPostingEvent> captor = ArgumentCaptor.forClass(FinancialPostingEvent.class);
        verify(publisher, times(2)).publishEvent(captor.capture());
        assertThat(captor.getAllValues().get(0).command().getPostingType()).isEqualTo(PostingType.EXPENSE_INCURRED);
        assertThat(captor.getAllValues().get(0).command().getSourceModule()).isEqualTo(SourceModule.EXPENSE);
        assertThat(captor.getAllValues().get(1).command().getPostingType()).isEqualTo(PostingType.EXPENSE_PAID);
    }
}
