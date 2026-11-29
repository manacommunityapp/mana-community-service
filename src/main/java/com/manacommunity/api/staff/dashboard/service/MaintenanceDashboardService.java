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
public class MaintenanceDashboardService {

    private final StaffRepository staffRepository;

    @Data @Builder
    public static class MaintenanceDashboard {
        private long totalTechnicians;
        private long available;
        private long onLeave;
    }

    @Transactional(readOnly = true)
    public MaintenanceDashboard getDashboard(Long communityId) {
        List<Staff> all = staffRepository.findByCommunityIdAndCategory(communityId, StaffCategory.MAINTENANCE_TECHNICIAN);
        long available = all.stream().filter(s -> s.getStatus() == StaffStatus.ACTIVE).count();
        long onLeave = all.stream().filter(s -> s.getStatus() == StaffStatus.ON_LEAVE).count();
        return MaintenanceDashboard.builder()
                .totalTechnicians(all.size()).available(available).onLeave(onLeave)
                .build();
    }
}
