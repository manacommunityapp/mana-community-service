package com.manacommunity.api.staff.vendor.repository;

import com.manacommunity.api.staff.vendor.entity.VendorStaffContract;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface VendorStaffContractRepository extends JpaRepository<VendorStaffContract, Long> {
    List<VendorStaffContract> findByCommunityIdAndStatus(Long communityId, String status);
    List<VendorStaffContract> findByVendorIdAndStatus(Long vendorId, String status);
    List<VendorStaffContract> findByStatus(String status);
}
