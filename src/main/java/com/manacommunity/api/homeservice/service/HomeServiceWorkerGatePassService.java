package com.manacommunity.api.homeservice.service;

import com.manacommunity.api.homeservice.dto.HomeServiceGatePassScanRequest;
import com.manacommunity.api.homeservice.model.entity.GatePassScanLogEntity;
import com.manacommunity.api.homeservice.model.entity.WorkerGatePassRecordEntity;
import com.manacommunity.api.homeservice.model.enums.HomeServiceGatePassStatus;
import com.manacommunity.api.homeservice.repository.GatePassScanLogRepository;
import com.manacommunity.api.homeservice.repository.WorkerGatePassRecordRepository;
import com.manacommunity.api.homeservice.repository.HomeServiceWorkerRepository;
import com.manacommunity.api.homeservice.exception.HomeServiceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Service("homeServiceWorkerGatePassService")
@RequiredArgsConstructor
public class HomeServiceWorkerGatePassService {
    private final WorkerGatePassRecordRepository gatePassRepository;
    private final GatePassScanLogRepository scanLogRepository;
    private final HomeServiceWorkerRepository workerRepository;

    public WorkerGatePassRecordEntity getGatePass(String workerId, String communityId) {
        requireCommunity(communityId);
        var worker = requireWorker(workerId, communityId);
        if (!Boolean.TRUE.equals(worker.getActive()) || worker.getVerificationStatus() != com.manacommunity.api.homeservice.model.enums.HomeServiceVerificationStatus.VERIFIED) {
            throw new org.springframework.security.access.AccessDeniedException("A valid gate pass can only be issued for an active verified worker.");
        }
        return gatePassRepository.findTopByWorkerIdAndCommunityIdOrderByCreatedAtDesc(workerId, communityId)
                .orElseGet(() -> {
                    WorkerGatePassRecordEntity pass = WorkerGatePassRecordEntity.builder()
                            .id(UUID.randomUUID().toString())
                            .workerId(workerId)
                            .communityId(communityId)
                            .validFrom(LocalDate.now())
                            .validTo(LocalDate.now().plusMonths(6))
                            .qrTokenHash("MANA-SEC-QR-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase())
                            .status(HomeServiceGatePassStatus.ACTIVE)
                            .createdAt(LocalDateTime.now())
                            .build();
                    return gatePassRepository.save(pass);
                });
    }

    @Transactional
    public GatePassScanLogEntity recordScan(HomeServiceGatePassScanRequest req, String communityId) {
        requireCommunity(communityId);
        WorkerGatePassRecordEntity pass = gatePassRepository.findById(req.getGatePassId())
                .orElseThrow(() -> new HomeServiceNotFoundException("Gate pass not found."));
        if (!communityId.equals(pass.getCommunityId()) || !pass.getWorkerId().equals(req.getWorkerId())) {
            throw new org.springframework.security.access.AccessDeniedException("Gate pass is outside the active community.");
        }
        requireWorker(req.getWorkerId(), communityId);
        LocalDate today = LocalDate.now();
        if (pass.getStatus() != HomeServiceGatePassStatus.ACTIVE || today.isBefore(pass.getValidFrom()) || today.isAfter(pass.getValidTo())) {
            throw new org.springframework.security.access.AccessDeniedException("Gate pass is not currently valid.");
        }
        GatePassScanLogEntity log = GatePassScanLogEntity.builder()
                .id(UUID.randomUUID().toString())
                .gatePassId(req.getGatePassId())
                .workerId(req.getWorkerId())
                .scanType(req.getScanType())
                .gateName(req.getGateName())
                .guardUserId(req.getGuardUserId())
                .guardName(req.getGuardName())
                .scanTime(LocalDateTime.now())
                .build();
        return scanLogRepository.save(log);
    }

    public List<GatePassScanLogEntity> getScanHistory(String workerId, String communityId) {
        requireCommunity(communityId);
        requireWorker(workerId, communityId);
        return scanLogRepository.findByWorkerIdOrderByScanTimeDesc(workerId);
    }

    private void requireCommunity(String communityId) {
        Long activeCommunityId = com.manacommunity.api.config.tenant.TenantContext.getCommunityId();
        if (activeCommunityId == null || !String.valueOf(activeCommunityId).equals(communityId)) {
            throw new org.springframework.security.access.AccessDeniedException("Requested community does not match the active tenant.");
        }
    }

    private com.manacommunity.api.homeservice.model.entity.HomeServiceWorkerEntity requireWorker(String workerId, String communityId) {
        var worker = workerRepository.findById(workerId)
                .orElseThrow(() -> new HomeServiceNotFoundException("Worker not found."));
        if (!communityId.equals(worker.getCommunityId())) {
            throw new org.springframework.security.access.AccessDeniedException("Worker is outside the active community.");
        }
        return worker;
    }
}
