package com.manacommunity.api.vendor.gst;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface VendorSalesInvoiceRepository extends JpaRepository<VendorSalesInvoice, Long> {
    List<VendorSalesInvoice> findByVendorIdAndInvoiceDateBetweenOrderByInvoiceDateDescIdDesc(Long vendorId, LocalDate from, LocalDate to);

    Optional<VendorSalesInvoice> findByIdAndVendorId(Long id, Long vendorId);
}
