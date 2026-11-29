package com.manacommunity.api.staff.dashboard.service;

import com.manacommunity.api.staff.entity.AttendanceAnomaly;
import com.manacommunity.api.staff.repository.AttendanceAnomalyRepository;
import com.manacommunity.api.staff.repository.StaffRepository;
import com.manacommunity.api.staff.enums.StaffCategory;
import lombok.Builder;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;

@Service
@RequiredArgsConstructor
public class SecurityManagerDashboardService {

    private final StaffRepository staffRepository;
    private final AttendanceAnomalyRepository anomalyRepository;

    @Data @Builder
    public static class SecurityDashboard {
        private long totalGuards;
        private long activeGuards;
        private long pendingAnomalies;
        private List<AttendanceAnomaly> recentAnomalies;
    }

    @Transactional(readOnly = true)
    public SecurityDashboard getDashboard(Long communityId) {
        long total = staffRepository.findByCommunityIdAndCategory(communityId, StaffCategory.GUARD).size();
        long active = staffRepository.findActiveByCategory(communityId, StaffCategory.GUARD).size();
        List<AttendanceAnomaly> flagged = anomalyRepository.findByCommunityIdAndStatus(communityId, "FLAGGED");
        return SecurityDashboard.builder()
                .totalGuards(total)
                .activeGuards(active)
                .pendingAnomalies(flagged.size())
                .recentAnomalies(flagged.stream().limit(10).toList())
                .build();
    }
}
