package com.manacommunity.api.staff.service.dashboard;
import com.manacommunity.api.staff.vendor.entity.VendorAttendanceInvoice;
import com.manacommunity.api.staff.vendor.entity.VendorStaffContract;
import com.manacommunity.api.staff.vendor.repository.VendorAttendanceInvoiceRepository;
import com.manacommunity.api.staff.vendor.repository.VendorStaffContractRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.util.List;
@Service
@RequiredArgsConstructor
public class VendorManagerDashboardService {
    private final VendorStaffContractRepository contractRepository;
    private final VendorAttendanceInvoiceRepository invoiceRepository;
    public List<VendorStaffContract> getActiveContracts(Long communityId) { return contractRepository.findByCommunityIdAndStatus(communityId, "ACTIVE"); }
    public List<VendorAttendanceInvoice> getPendingInvoices(Long communityId) { return invoiceRepository.findByCommunityIdAndStatus(communityId, "PENDING_APPROVAL"); }
}
