package com.manacommunity.api.staff.dashboard.service;

import com.manacommunity.api.staff.vendor.entity.VendorAttendanceInvoice;
import com.manacommunity.api.staff.vendor.entity.VendorStaffContract;
import com.manacommunity.api.staff.vendor.repository.VendorAttendanceInvoiceRepository;
import com.manacommunity.api.staff.vendor.repository.VendorStaffContractRepository;
import lombok.Builder;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.util.List;

@Service
@RequiredArgsConstructor
public class VendorManagerDashboardService {

    private final VendorStaffContractRepository contractRepository;
    private final VendorAttendanceInvoiceRepository invoiceRepository;

    @Data @Builder
    public static class VendorDashboard {
        private long activeContracts;
        private long pendingInvoices;
        private BigDecimal totalPendingPayable;
    }

    @Transactional(readOnly = true)
    public VendorDashboard getDashboard(Long communityId) {
        List<VendorStaffContract> active = contractRepository.findByCommunityIdAndStatus(communityId, "ACTIVE");
        List<VendorAttendanceInvoice> pending = invoiceRepository.findByCommunityIdAndStatus(communityId, "PENDING_APPROVAL");
        BigDecimal total = pending.stream().map(VendorAttendanceInvoice::getNetPayable)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return VendorDashboard.builder()
                .activeContracts(active.size()).pendingInvoices(pending.size()).totalPendingPayable(total)
                .build();
    }
}
