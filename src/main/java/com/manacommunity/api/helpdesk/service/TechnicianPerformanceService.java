package com.manacommunity.api.helpdesk.service;

import com.manacommunity.api.helpdesk.entity.Ticket;
import com.manacommunity.api.helpdesk.repository.TechnicianRepository;
import com.manacommunity.api.helpdesk.repository.TicketRepository;
import lombok.Builder;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class TechnicianPerformanceService {

    private final TicketRepository ticketRepository;
    private final TechnicianRepository technicianRepository;

    @Data
    @Builder
    public static class TechnicianMetrics {
        private Long technicianId;
        private String technicianName;
        private long totalAssigned;
        private long resolved;
        private long slaBreached;
        private double avgResolutionHours;
        private double slaCompliancePct;
        private double avgCsatRating;
        private long reopened;
        private double reopenRatePct;
    }

    /**
     * Returns per-technician performance metrics for all staff assigned to tickets
     * in the given community.
     */
    @Transactional(readOnly = true)
    public List<TechnicianMetrics> computeForCommunity(Long communityId) {
        List<Ticket> all = ticketRepository.findByCommunityIdOrderByCreatedAtDesc(communityId);

        Map<Long, List<Ticket>> byAssignee = all.stream()
                .filter(t -> t.getAssignedTo() != null)
                .collect(Collectors.groupingBy(t -> t.getAssignedTo().getId()));

        return byAssignee.entrySet().stream()
                .map(entry -> buildMetrics(entry.getKey(), entry.getValue()))
                .collect(Collectors.toList());
    }

    private TechnicianMetrics buildMetrics(Long technicianId, List<Ticket> tickets) {
        String name = tickets.get(0).getAssignedTo().getFullName();
        long total = tickets.size();
        long resolved = 0, slaBreached = 0, csatCount = 0, reopened = 0;
        double totalResolutionHours = 0, totalCsat = 0;

        for (Ticket t : tickets) {
            if (t.getStatus() == Ticket.TicketStatus.RESOLVED || t.getStatus() == Ticket.TicketStatus.CLOSED) {
                resolved++;
                if (t.getResolvedAt() != null && t.getCreatedAt() != null) {
                    totalResolutionHours += Duration.between(t.getCreatedAt(), t.getResolvedAt()).toMinutes() / 60.0;
                }
                if (t.getSlaDueAt() != null && t.getResolvedAt() != null
                        && t.getResolvedAt().isAfter(t.getSlaDueAt())) {
                    slaBreached++;
                }
            } else if (t.getSlaDueAt() != null
                    && java.time.LocalDateTime.now().isAfter(t.getSlaDueAt())) {
                slaBreached++;
            }
            if (t.getSatisfactionRating() != null && t.getSatisfactionRating() > 0) {
                totalCsat += t.getSatisfactionRating();
                csatCount++;
            }
            if (t.getReopenCount() > 0) reopened++;
        }

        double avgHours = resolved > 0 ? round(totalResolutionHours / resolved) : 0;
        double slaCompliance = total > 0 ? round((total - slaBreached) * 100.0 / total) : 100.0;
        double avgCsat = csatCount > 0 ? round(totalCsat / csatCount) : 0;
        double reopenRate = total > 0 ? round(reopened * 100.0 / total) : 0;

        return TechnicianMetrics.builder()
                .technicianId(technicianId)
                .technicianName(name)
                .totalAssigned(total)
                .resolved(resolved)
                .slaBreached(slaBreached)
                .avgResolutionHours(avgHours)
                .slaCompliancePct(slaCompliance)
                .avgCsatRating(avgCsat)
                .reopened(reopened)
                .reopenRatePct(reopenRate)
                .build();
    }

    private static double round(double val) {
        return BigDecimal.valueOf(val).setScale(1, RoundingMode.HALF_UP).doubleValue();
    }
}
