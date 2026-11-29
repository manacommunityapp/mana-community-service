package com.manacommunity.api.staff.dashboard.service;

import com.manacommunity.api.staff.entity.Staff;
import com.manacommunity.api.staff.repository.StaffRepository;
import com.manacommunity.api.staff.enums.StaffCategory;
import com.manacommunity.api.staff.enums.StaffStatus;
import lombok.Builder;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;

@Service
@RequiredArgsConstructor
public class HousekeepingDashboardService {

    private final StaffRepository staffRepository;

    @Data @Builder
    public static class HousekeepingDashboard {
        private long totalStaff;
        private long onDuty;
        private long onLeave;
        private long complianceHold;
    }

    @Transactional(readOnly = true)
    public HousekeepingDashboard getDashboard(Long communityId) {
        List<Staff> all = staffRepository.findByCommunityIdAndCategory(communityId, StaffCategory.HOUSEKEEPING);
        long onDuty = all.stream().filter(s -> s.getStatus() == StaffStatus.ACTIVE).count();
        long onLeave = all.stream().filter(s -> s.getStatus() == StaffStatus.ON_LEAVE).count();
        long hold = all.stream().filter(s -> s.getStatus() == StaffStatus.COMPLIANCE_HOLD).count();
        return HousekeepingDashboard.builder()
                .totalStaff(all.size()).onDuty(onDuty).onLeave(onLeave).complianceHold(hold)
                .build();
    }
}
