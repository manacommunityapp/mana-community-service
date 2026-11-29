package com.manacommunity.api.cfbos.payment.service;

import com.manacommunity.api.cfbos.invoice.entity.CfbosInvoice;
import com.manacommunity.api.cfbos.invoice.repository.CfbosInvoiceRepository;
import com.manacommunity.api.cfbos.payment.entity.CfbosPayment;
import com.manacommunity.api.cfbos.payment.entity.InvoicePaymentAllocation;
import com.manacommunity.api.cfbos.payment.repository.CfbosPaymentRepository;
import com.manacommunity.api.cfbos.payment.repository.InvoicePaymentAllocationRepository;
import com.manacommunity.api.cfbos.shared.exception.CfbosException;
import com.manacommunity.api.cfbos.shared.exception.CfbosResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

@Service
@RequiredArgsConstructor
public class InvoiceAllocationService {

    private final CfbosPaymentRepository paymentRepository;
    private final CfbosInvoiceRepository invoiceRepository;
    private final InvoicePaymentAllocationRepository allocationRepository;

    public record AllocationRequest(Long invoiceId, BigDecimal amount) {}

    /**
     * Allocates portions of {@code paymentId} across the given invoices.
     * Validates that the total allocation does not exceed the payment's
     * unapplied balance and that each invoice is not over-allocated.
     */
    @Transactional
    public List<InvoicePaymentAllocation> allocate(Long paymentId,
                                                    List<AllocationRequest> requests,
                                                    Long allocatedBy) {
        CfbosPayment payment = paymentRepository.findById(paymentId)
                .orElseThrow(() -> new CfbosResourceNotFoundException("CfbosPayment", paymentId));

        BigDecimal totalRequested = requests.stream()
                .map(AllocationRequest::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        if (totalRequested.compareTo(payment.getUnappliedAmount()) > 0) {
            throw new CfbosException(
                    "Allocation total " + totalRequested
                    + " exceeds unapplied balance " + payment.getUnappliedAmount()
                    + " on payment " + payment.getPaymentNumber());
        }

        List<InvoicePaymentAllocation> saved = requests.stream().map(req -> {
            CfbosInvoice invoice = invoiceRepository.findById(req.invoiceId())
                    .orElseThrow(() -> new CfbosResourceNotFoundException("CfbosInvoice", req.invoiceId()));

            BigDecimal alreadyAllocated = allocationRepository.sumAllocatedForInvoice(req.invoiceId());
            BigDecimal invoiceOutstanding = invoice.getTotalAmount().subtract(alreadyAllocated);

            if (req.amount().compareTo(invoiceOutstanding) > 0) {
                throw new CfbosException(
                        "Allocation " + req.amount() + " exceeds outstanding balance "
                        + invoiceOutstanding + " on invoice " + invoice.getInvoiceNumber());
            }

            return allocationRepository.save(InvoicePaymentAllocation.builder()
                    .paymentId(paymentId)
                    .invoiceId(req.invoiceId())
                    .allocatedAmount(req.amount())
                    .allocationDate(LocalDate.now())
                    .createdBy(allocatedBy)
                    .build());
        }).toList();

        // Update payment applied/unapplied balances.
        payment.setAppliedAmount(payment.getAppliedAmount().add(totalRequested));
        payment.setUnappliedAmount(payment.getUnappliedAmount().subtract(totalRequested));
        paymentRepository.save(payment);

        return saved;
    }

    public List<InvoicePaymentAllocation> getAllocationsForInvoice(Long invoiceId) {
        return allocationRepository.findByInvoiceId(invoiceId);
    }

    public List<InvoicePaymentAllocation> getAllocationsForPayment(Long paymentId) {
        return allocationRepository.findByPaymentId(paymentId);
    }

    public BigDecimal outstandingBalance(Long invoiceId) {
        CfbosInvoice invoice = invoiceRepository.findById(invoiceId)
                .orElseThrow(() -> new CfbosResourceNotFoundException("CfbosInvoice", invoiceId));
        BigDecimal allocated = allocationRepository.sumAllocatedForInvoice(invoiceId);
        return invoice.getTotalAmount().subtract(allocated);
    }
}
