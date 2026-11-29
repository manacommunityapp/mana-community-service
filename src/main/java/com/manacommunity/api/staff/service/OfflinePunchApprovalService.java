package com.manacommunity.api.staff.service;

import com.manacommunity.api.staff.entity.AttendanceAnomaly;
import com.manacommunity.api.staff.repository.AttendanceAnomalyRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
public class OfflinePunchApprovalService {

    private final AttendanceAnomalyRepository anomalyRepository;

    @Transactional
    public void approve(Long anomalyId, Long approvedBy) {
        anomalyRepository.findById(anomalyId).ifPresent(a -> {
            a.setStatus("REVIEWED");
            a.setReviewedAt(LocalDateTime.now());
            a.setReviewedBy(approvedBy);
            anomalyRepository.save(a);
        });
    }

    @Transactional
    public void reject(Long anomalyId, Long rejectedBy) {
        anomalyRepository.findById(anomalyId).ifPresent(a -> {
            a.setStatus("REJECTED");
            a.setReviewedAt(LocalDateTime.now());
            a.setReviewedBy(rejectedBy);
            anomalyRepository.save(a);
        });
    }

    @Scheduled(cron = "0 0 * * * *")
    @Transactional
    public void processExpiredOfflinePunches() {
        LocalDateTime cutoff24h = LocalDateTime.now().minusHours(24);
        LocalDateTime cutoff3d = LocalDateTime.now().minusDays(3);
        List<AttendanceAnomaly> pending = anomalyRepository.findAllByStatus("FLAGGED");
        for (AttendanceAnomaly anomaly : pending) {
            if (anomaly.getAnomalyType().name().startsWith("OFFLINE_SYNC")) {
                if (anomaly.getFlaggedAt().isBefore(cutoff3d)) {
                    anomaly.setStatus("ESCALATED");
                    anomalyRepository.save(anomaly);
                } else if (anomaly.getFlaggedAt().isBefore(cutoff24h)) {
                    anomaly.setStatus("AUTO_REJECTED");
                    anomalyRepository.save(anomaly);
                }
            }
        }
    }
}
