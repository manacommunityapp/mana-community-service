package com.manacommunity.api.cfbos.payment.repository;

import com.manacommunity.api.cfbos.payment.entity.InvoicePaymentAllocation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.List;

@Repository
public interface InvoicePaymentAllocationRepository extends JpaRepository<InvoicePaymentAllocation, Long> {

    List<InvoicePaymentAllocation> findByPaymentId(Long paymentId);

    List<InvoicePaymentAllocation> findByInvoiceId(Long invoiceId);

    @Query("SELECT COALESCE(SUM(a.allocatedAmount), 0) FROM InvoicePaymentAllocation a WHERE a.invoiceId = :invoiceId")
    BigDecimal sumAllocatedForInvoice(@Param("invoiceId") Long invoiceId);

    @Query("SELECT COALESCE(SUM(a.allocatedAmount), 0) FROM InvoicePaymentAllocation a WHERE a.paymentId = :paymentId")
    BigDecimal sumAllocatedForPayment(@Param("paymentId") Long paymentId);
}
