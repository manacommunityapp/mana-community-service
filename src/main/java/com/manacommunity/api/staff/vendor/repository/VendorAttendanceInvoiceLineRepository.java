package com.manacommunity.api.staff.vendor.repository;

import com.manacommunity.api.staff.vendor.entity.VendorAttendanceInvoiceLine;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface VendorAttendanceInvoiceLineRepository extends JpaRepository<VendorAttendanceInvoiceLine, Long> {
    List<VendorAttendanceInvoiceLine> findByInvoiceId(Long invoiceId);
}
