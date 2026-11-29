package com.manacommunity.api.staff.repository;

import com.manacommunity.api.staff.entity.Staff;
import com.manacommunity.api.staff.enums.StaffCategory;
import com.manacommunity.api.staff.enums.StaffStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.Optional;

public interface StaffRepository extends JpaRepository<Staff, Long> {
    List<Staff> findByCommunityIdAndStatus(Long communityId, StaffStatus status);
    List<Staff> findByCommunityIdAndCategory(Long communityId, StaffCategory category);
    Optional<Staff> findByEmployeeCode(String employeeCode);
    @Query("SELECT s FROM Staff s WHERE s.communityId = :cid AND s.status = 'ACTIVE' AND s.category = :cat")
    List<Staff> findActiveByCategory(@Param("cid") Long communityId, @Param("cat") StaffCategory category);
    List<Staff> findByVendorId(Long vendorId);
}
