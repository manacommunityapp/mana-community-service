package com.manacommunity.api.staff.vendor.repository;

import com.manacommunity.api.staff.vendor.entity.VendorAttendanceInvoice;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface VendorAttendanceInvoiceRepository extends JpaRepository<VendorAttendanceInvoice, Long> {
    Optional<VendorAttendanceInvoice> findByContractIdAndInvoiceMonth(Long contractId, String invoiceMonth);
    List<VendorAttendanceInvoice> findByCommunityIdAndStatus(Long communityId, String status);
    List<VendorAttendanceInvoice> findByVendorIdAndInvoiceMonth(Long vendorId, String invoiceMonth);
}
