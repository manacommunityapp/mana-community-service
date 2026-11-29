package com.manacommunity.api.staff.service.dashboard;
import com.manacommunity.api.staff.entity.Staff;
import com.manacommunity.api.staff.enums.StaffCategory;
import com.manacommunity.api.staff.repository.StaffRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.util.List;
@Service
@RequiredArgsConstructor
public class HousekeepingDashboardService {
    private final StaffRepository staffRepository;
    public List<Staff> getHousekeepingStaff(Long communityId) { return staffRepository.findByCommunityIdAndCategory(communityId, StaffCategory.HOUSEKEEPING); }
    public List<Staff> getGardeningStaff(Long communityId) { return staffRepository.findByCommunityIdAndCategory(communityId, StaffCategory.GARDENER); }
}
