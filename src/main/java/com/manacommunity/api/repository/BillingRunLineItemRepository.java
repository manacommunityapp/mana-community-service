package com.manacommunity.api.repository;

import com.manacommunity.api.model.BillingRunLineItem;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface BillingRunLineItemRepository extends JpaRepository<BillingRunLineItem, Long> {

    List<BillingRunLineItem> findByBillingRunId(Long billingRunId);

    Optional<BillingRunLineItem> findByBillingRunIdAndResidentId(Long billingRunId, Long residentId);

    Optional<BillingRunLineItem> findByBillingRunIdAndResidentIdAndFlatNo(Long billingRunId, Long residentId, String flatNo);

    /** The charge breakdown of the invoices a billing run raised. */
    List<BillingRunLineItem> findByInvoiceIdIn(java.util.Collection<Long> invoiceIds);

    long countByBillingRunIdAndStatus(Long billingRunId, String status);

    List<BillingRunLineItem> findByBillingRunIdAndStatus(Long billingRunId, String status);

    /** Unpaid invoices raised against any of the given flat labels. */
    @org.springframework.data.jpa.repository.Query("SELECT l.invoice FROM BillingRunLineItem l "
            + "WHERE l.invoice.community.id = :communityId AND UPPER(l.flatNo) IN :flatLabels "
            + "AND UPPER(l.invoice.status) NOT IN ('PAID', 'CANCELLED')")
    List<com.manacommunity.api.model.Invoice> findUnpaidInvoicesForFlats(
            @org.springframework.data.repository.query.Param("communityId") Long communityId,
            @org.springframework.data.repository.query.Param("flatLabels") java.util.Collection<String> flatLabels);
}
