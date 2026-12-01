package com.manacommunity.api.homeservice.service;

import com.manacommunity.api.homeservice.dto.HomeServiceReportRequest;
import com.manacommunity.api.homeservice.model.entity.HomeServiceReportEntity;
import com.manacommunity.api.homeservice.model.enums.HomeServiceReportStatus;
import com.manacommunity.api.homeservice.repository.HomeServiceReportRepository;
import com.manacommunity.api.homeservice.repository.HomeServiceWorkerRepository;
import com.manacommunity.api.config.tenant.TenantContext;
import com.manacommunity.api.user.model.AppUser;
import org.springframework.security.access.AccessDeniedException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Service("homeServiceReportService")
@RequiredArgsConstructor
public class HomeServiceReportService {
    private final HomeServiceReportRepository reportRepository;
    private final HomeServiceWorkerRepository workerRepository;

    @Transactional
    public HomeServiceReportEntity createReport(HomeServiceReportRequest req, AppUser actor) {
        String communityId = String.valueOf(TenantContext.requireCommunityId());
        if (actor.getCommunity() == null || !communityId.equals(String.valueOf(actor.getCommunity().getId()))) throw new AccessDeniedException("Reporter is outside the active community.");
        var worker = workerRepository.findById(req.getWorkerId())
                .orElseThrow(() -> new com.manacommunity.api.homeservice.exception.HomeServiceNotFoundException("Worker not found."));
        if (!communityId.equals(worker.getCommunityId())) throw new AccessDeniedException("Worker is outside the active community.");
        HomeServiceReportEntity report = HomeServiceReportEntity.builder()
                .id(UUID.randomUUID().toString())
                .communityId(communityId)
                .workerId(req.getWorkerId())
                .workerName(worker.getDisplayName())
                .reporterUserId(String.valueOf(actor.getId()))
                .reporterName(actor.getName())
                .category(req.getCategory())
                .severity(req.getSeverity())
                .description(req.getDescription())
                .status(HomeServiceReportStatus.OPEN)
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .build();
        return reportRepository.save(report);
    }

    public List<HomeServiceReportEntity> getCommunityReports(String communityId) {
        Long active = TenantContext.requireCommunityId();
        if (!String.valueOf(active).equals(communityId)) throw new AccessDeniedException("Requested community does not match the active tenant.");
        return reportRepository.findByCommunityIdOrderByCreatedAtDesc(communityId);
    }
}
