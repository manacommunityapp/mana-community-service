package com.manacommunity.api.finance.service;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.model.Invoice;
import com.manacommunity.api.payments.entity.PaymentOrder;
import com.manacommunity.api.payments.exception.PaymentVerificationException;
import com.manacommunity.api.payments.model.PaymentGateway;
import com.manacommunity.api.payments.model.PaymentOrderStatus;
import com.manacommunity.api.payments.model.PaymentReferenceType;
import com.manacommunity.api.payments.repository.PaymentOrderRepository;
import com.manacommunity.api.repository.InvoiceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * What a maintenance invoice still owes, and every payment that reduces it. Payments are rows of the
 * shared payment ledger, so an invoice is PAID only when they add up to its total.
 */
@Service
@RequiredArgsConstructor
public class InvoiceSettlementService {

    private static final PaymentReferenceType TYPE = PaymentReferenceType.MAINTENANCE_BILL;
    private static final String PAID = "PAID";
    private static final String PARTIAL = "PARTIAL";

    private final InvoiceRepository invoices;
    private final PaymentOrderRepository orders;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private PaymentReceiptNotifier receipts;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private org.springframework.context.ApplicationEventPublisher eventPublisher;

    public BigDecimal paid(Long invoiceId) {
        return orders.findByReferenceTypeAndReferenceId(TYPE, invoiceId).stream()
                .filter(o -> o.getStatus() == PaymentOrderStatus.SUCCESS
                        || o.getStatus() == PaymentOrderStatus.PARTIALLY_REFUNDED)
                .map(o -> o.getAmount().subtract(orZero(o.getRefundedAmount())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** Ledger totals for many invoices in one query. */
    public Map<Long, BigDecimal> paidFor(Collection<Invoice> list) {
        Map<Long, BigDecimal> totals = new HashMap<>();
        if (!list.isEmpty()) {
            orders.sumPaidForInvoices(list.stream().map(Invoice::getId).toList())
                    .forEach(row -> totals.put((Long) row[0], (BigDecimal) row[1]));
        }
        return totals;
    }

    /** Amount received against an invoice; one marked PAID counts in full however it was settled. */
    public static BigDecimal received(Invoice invoice, BigDecimal ledger) {
        BigDecimal total = orZero(invoice.getTotalAmount());
        return PAID.equalsIgnoreCase(invoice.getStatus()) ? total : orZero(ledger).min(total);
    }

    public static BigDecimal owed(Invoice invoice, BigDecimal ledger) {
        return orZero(invoice.getTotalAmount()).subtract(received(invoice, ledger)).max(BigDecimal.ZERO);
    }

    public BigDecimal outstanding(Invoice invoice) {
        return owed(invoice, paid(invoice.getId()));
    }

    /** The amount a payment may be for: the whole balance, or a smaller part of it when one is asked for. */
    public BigDecimal payable(Invoice invoice, BigDecimal requested) {
        BigDecimal open = outstanding(invoice);
        if (open.signum() <= 0) {
            throw new IllegalStateException("This invoice has no amount left to pay.");
        }
        if (requested == null) {
            return open;
        }
        if (requested.signum() <= 0 || requested.stripTrailingZeros().scale() > 2) {
            throw new InvalidInputException("Enter a positive amount in rupees and paise.");
        }
        if (requested.compareTo(open) > 0) {
            throw new InvalidInputException("Only Rs " + open.toPlainString() + " is outstanding on this invoice.");
        }
        return requested;
    }

    /** Prices a payment order raised through the shared payments API. */
    @Transactional(readOnly = true)
    public BigDecimal priceOrder(Long invoiceId, Long communityId, Long payerId, boolean staff, BigDecimal requested) {
        Invoice invoice = invoices.findByIdAndCommunityId(invoiceId, communityId)
                .orElseThrow(() -> new ResourceNotFoundException("Invoice", invoiceId));
        if (!staff && (invoice.getResident() == null || !invoice.getResident().getId().equals(payerId))) {
            throw new AccessDeniedException("You do not have permission to pay this invoice.");
        }
        return payable(invoice, requested);
    }

    /** Remembers which invoice and amount a gateway order was raised for. */
    @Transactional
    public PaymentOrder open(Invoice invoice, BigDecimal amount, String gatewayOrderId, Long payerId) {
        return orders.save(order(invoice, amount, PaymentGateway.RAZORPAY, payerId)
                .gatewayOrderId(gatewayOrderId)
                .status(PaymentOrderStatus.INITIATED)
                .build());
    }

    /** The order raised for this invoice; a gateway order for anything else is refused. */
    public PaymentOrder pendingOrder(Invoice invoice, String gatewayOrderId) {
        return orders.findByGatewayAndGatewayOrderId(PaymentGateway.RAZORPAY, gatewayOrderId)
                .filter(o -> o.getReferenceType() == TYPE && invoice.getId().equals(o.getReferenceId()))
                .orElseThrow(() -> new PaymentVerificationException(
                        "This payment order does not belong to the selected invoice."));
    }

    /**
     * Books a gateway order whose signature has been verified.
     *
     * @return the amount newly received; zero if the order had already been booked
     */
    @Transactional
    public BigDecimal confirm(Invoice invoice, PaymentOrder order, String gatewayPaymentId) {
        invoices.lockForSettlement(invoice.getId());
        if (order.getStatus() == PaymentOrderStatus.SUCCESS) {
            return BigDecimal.ZERO;
        }
        if (order.getStatus().isTerminal()
                || orders.existsByGatewayPaymentIdAndStatus(gatewayPaymentId, PaymentOrderStatus.SUCCESS)) {
            throw new PaymentVerificationException("This payment cannot be used again.");
        }
        BigDecimal before = paid(invoice.getId());
        order.setStatus(PaymentOrderStatus.SUCCESS);
        order.setGatewayPaymentId(gatewayPaymentId);
        PaymentOrder savedOrder = orders.save(order);
        apply(invoice, before.add(order.getAmount()), false);
        announce(invoice, order.getAmount(), before.add(order.getAmount()), order.getGateway() == null ? null : order.getGateway().name());
        publishOrderPosting(invoice, savedOrder, order.getAmount());
        return order.getAmount();
    }

    /** Books money already received: from the wallet, or taken at the office. */
    @Transactional
    public void record(Invoice invoice, BigDecimal amount, PaymentGateway gateway, Long payerId) {
        invoices.lockForSettlement(invoice.getId());
        BigDecimal before = paid(invoice.getId());
        if (amount.compareTo(owed(invoice, before)) > 0) {
            throw new IllegalStateException("The invoice balance changed. Reload and try again.");
        }
        PaymentOrder savedOrder = orders.save(order(invoice, amount, gateway, payerId).status(PaymentOrderStatus.SUCCESS).build());
        apply(invoice, before.add(amount), false);
        announce(invoice, amount, before.add(amount), gateway == null ? null : gateway.name());
        publishOrderPosting(invoice, savedOrder, amount);
    }

    private void publishOrderPosting(Invoice invoice, PaymentOrder savedOrder, BigDecimal amount) {
        if (eventPublisher == null || savedOrder == null || savedOrder.getId() == null
                || savedOrder.getCommunityId() == null || amount == null || amount.signum() <= 0) {
            return;
        }
        PaymentGateway gw = savedOrder.getGateway() != null ? savedOrder.getGateway() : PaymentGateway.RAZORPAY;
        com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand.PaymentChannel channel =
                gw == PaymentGateway.MANUAL
                        ? com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand.PaymentChannel.CASH
                        : com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand.PaymentChannel.BANK;
        eventPublisher.publishEvent(new com.manacommunity.api.cfbos.accounting.event.FinancialPostingEvent(
                com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand.builder()
                        .communityId(savedOrder.getCommunityId())
                        .sourceModule(com.manacommunity.api.cfbos.shared.enums.SourceModule.MAINTENANCE)
                        .sourceDocumentType(gw.name() + "_ORDER")
                        .sourceDocumentId(savedOrder.getId())
                        .postingType(com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand.PostingType.PAYMENT_CAPTURED)
                        .paymentChannel(channel)
                        .baseAmount(amount)
                        .entryDate(java.time.LocalDate.now())
                        .narration("Maintenance invoice settled (" + gw.name() + "): "
                                + (invoice.getInvoiceNumber() != null ? invoice.getInvoiceNumber() : invoice.getId()))
                        .clearReceivable(true)
                        .build()));
    }

    private void announce(Invoice invoice, BigDecimal received, BigDecimal ledger, String mode) {
        if (receipts != null) {
            receipts.received(invoice, received, owed(invoice, ledger), ledger, mode);
        }
    }

    /** Brings an invoice's status in line with the ledger after a payment elsewhere succeeds or fails. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void refresh(Long invoiceId) {
        invoices.lockForSettlement(invoiceId).ifPresent(invoice -> apply(invoice, paid(invoiceId), true));
    }

    /** @param announce tell the resident when the invoice moves to part or fully paid */
    private void apply(Invoice invoice, BigDecimal ledger, boolean announce) {
        if (PAID.equalsIgnoreCase(invoice.getStatus()) || ledger.signum() <= 0) {
            return;
        }
        String before = invoice.getStatus();
        if (ledger.compareTo(orZero(invoice.getTotalAmount())) >= 0) {
            invoice.setStatus(PAID);
            invoice.setPaidAt(LocalDateTime.now());
        } else {
            invoice.setStatus(PARTIAL);
        }
        invoices.save(invoice);
        if (announce && !invoice.getStatus().equalsIgnoreCase(before)) {
            announce(invoice, null, ledger, null);
        }
    }

    private static PaymentOrder.PaymentOrderBuilder order(Invoice invoice, BigDecimal amount, PaymentGateway gateway,
                                                          Long payerId) {
        return PaymentOrder.builder()
                .communityId(invoice.getCommunity().getId())
                .idempotencyKey("mnt-" + invoice.getId() + "-" + UUID.randomUUID())
                .gateway(gateway)
                .referenceType(TYPE)
                .referenceId(invoice.getId())
                .payerUserId(payerId != null ? payerId : invoice.getResident().getId())
                .amount(amount)
                .grossAmount(amount);
    }

    private static BigDecimal orZero(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }
}
