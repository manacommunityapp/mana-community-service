package com.manacommunity.api.staff.service.dashboard;
import com.manacommunity.api.staff.entity.AttendanceAnomaly;
import com.manacommunity.api.staff.entity.Staff;
import com.manacommunity.api.staff.enums.StaffCategory;
import com.manacommunity.api.staff.enums.StaffStatus;
import com.manacommunity.api.staff.repository.AttendanceAnomalyRepository;
import com.manacommunity.api.staff.repository.StaffRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.util.List;
@Service
@RequiredArgsConstructor
public class SecurityManagerDashboardService {
    private final StaffRepository staffRepository;
    private final AttendanceAnomalyRepository anomalyRepository;
    public List<Staff> getActiveGuards(Long communityId) { return staffRepository.findByCommunityIdAndCategory(communityId, StaffCategory.GUARD); }
    public List<AttendanceAnomaly> getPendingAnomalies(Long communityId) { return anomalyRepository.findByCommunityIdAndStatus(communityId, "FLAGGED"); }
    public long countActiveStaff(Long communityId) { return staffRepository.findByCommunityIdAndStatus(communityId, StaffStatus.ACTIVE).size(); }
}
