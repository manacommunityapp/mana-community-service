package com.manacommunity.api.sports.service;

import com.manacommunity.api.sports.dto.SportsEventResponse;
import com.manacommunity.api.sports.dto.SportsTournamentResponse;
import com.manacommunity.api.sports.model.SportsEvent;
import com.manacommunity.api.sports.repository.SportsTournamentConfigRepository;
import com.manacommunity.api.sports.repository.SportsTournamentMatchRepository;
import com.manacommunity.api.sports.scheduler.SportsTournamentConfig;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;

@Service
@RequiredArgsConstructor
public class SportsEventPhaseService {

    private final SportsTournamentConfigRepository configRepo;
    private final SportsTournamentMatchRepository matchRepo;

    public record MatchBreakdown(
            long totalMatches,
            long draftMatches,
            long scheduledMatches,
            long liveMatches,
            long completedMatches,
            LocalDateTime nextMatchAt
    ) {
        public static final MatchBreakdown EMPTY = new MatchBreakdown(0, 0, 0, 0, 0, null);
    }

    @Transactional(readOnly = true)
    public Map<Long, SportsEventResponse.ScheduleSummary> summarizeByEventIds(Collection<Long> eventIds) {
        if (eventIds == null || eventIds.isEmpty()) {
            return Collections.emptyMap();
        }
        List<Long> cleanIds = eventIds.stream().filter(Objects::nonNull).distinct().toList();
        if (cleanIds.isEmpty()) {
            return Collections.emptyMap();
        }

        Map<Long, SportsTournamentConfig> configByEventId = new HashMap<>();
        for (SportsTournamentConfig cfg : configRepo.findByEventIdIn(cleanIds)) {
            if (cfg.getEvent() != null && cfg.getEvent().getId() != null) {
                configByEventId.putIfAbsent(cfg.getEvent().getId(), cfg);
            }
        }

        Map<Long, MatchBreakdown> countsByEventId = new HashMap<>();
        for (Object[] row : matchRepo.summarizeMatchesByEventIds(cleanIds)) {
            if (row == null || row[0] == null) continue;
            Long eventId = ((Number) row[0]).longValue();
            countsByEventId.put(eventId, parseBreakdownRow(row));
        }

        Map<Long, SportsEventResponse.ScheduleSummary> result = new HashMap<>(cleanIds.size());
        for (Long eventId : cleanIds) {
            SportsTournamentConfig cfg = configByEventId.get(eventId);
            MatchBreakdown bd = countsByEventId.getOrDefault(eventId, MatchBreakdown.EMPTY);
            result.put(eventId, SportsEventResponse.ScheduleSummary.builder()
                    .scheduleConfigured(cfg != null)
                    .configId(cfg != null ? cfg.getId() : null)
                    .configStatus(cfg != null && cfg.getStatus() != null ? cfg.getStatus().name() : null)
                    .totalMatches(bd.totalMatches())
                    .draftMatches(bd.draftMatches())
                    .scheduledMatches(bd.scheduledMatches())
                    .liveMatches(bd.liveMatches())
                    .completedMatches(bd.completedMatches())
                    .nextMatchAt(bd.nextMatchAt())
                    .build());
        }
        return result;
    }

    @Transactional(readOnly = true)
    public Map<Long, MatchBreakdown> summarizeByConfigIds(Collection<Long> configIds) {
        if (configIds == null || configIds.isEmpty()) {
            return Collections.emptyMap();
        }
        List<Long> cleanIds = configIds.stream().filter(Objects::nonNull).distinct().toList();
        if (cleanIds.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Long, MatchBreakdown> result = new HashMap<>(cleanIds.size());
        for (Object[] row : matchRepo.summarizeMatchesByConfigIds(cleanIds)) {
            if (row == null || row[0] == null) continue;
            Long cfgId = ((Number) row[0]).longValue();
            result.put(cfgId, parseBreakdownRow(row));
        }
        return result;
    }

    public String computeOperationalPhase(
            String eventStatus,
            Boolean auctionEnabled,
            String auctionStatus,
            SportsEventResponse.ScheduleSummary summary
    ) {
        String st = eventStatus != null ? eventStatus.trim().toUpperCase(Locale.ROOT) : "DRAFT";
        if ("CANCELLED".equals(st)) {
            return "CANCELLED";
        }
        if ("COMPLETED".equals(st)) {
            return "COMPLETED";
        }

        if (summary != null && summary.getTotalMatches() > 0) {
            long total = summary.getTotalMatches();
            long live = summary.getLiveMatches();
            long completed = summary.getCompletedMatches();
            long scheduled = summary.getScheduledMatches();
            long draft = summary.getDraftMatches();

            if (completed >= total && live == 0 && scheduled == 0 && draft == 0) {
                return "COMPLETED";
            }
            if (live > 0 || (completed > 0 && (scheduled > 0 || draft > 0))) {
                return "RUNNING";
            }
            if ("LIVE".equals(st)) {
                return "RUNNING";
            }
            if (scheduled > 0) {
                return "SCHEDULED";
            }
            if (draft > 0) {
                return "SCHEDULE_DRAFT";
            }
        }

        if ("LIVE".equals(st)) {
            return "NEEDS_SCHEDULE";
        }
        if ("REGISTRATION_OPEN".equals(st)) {
            return "REGISTRATION_OPEN";
        }
        if ("REGISTRATION_CLOSED".equals(st)) {
            if (Boolean.TRUE.equals(auctionEnabled)
                    && (auctionStatus == null || !"COMPLETED".equalsIgnoreCase(auctionStatus))) {
                return "NEEDS_AUCTION";
            }
            return "NEEDS_SCHEDULE";
        }
        return "NOT_STARTED";
    }

    public String computeOperationalPhaseFromConfig(
            SportsTournamentConfig cfg,
            MatchBreakdown bd
    ) {
        SportsEvent ev = cfg != null ? cfg.getEvent() : null;
        String evStatus = null;
        Boolean auctionEnabled = null;
        String auctionStatus = null;
        if (ev != null) {
            try {
                evStatus = ev.getStatus() != null ? ev.getStatus().name() : null;
                auctionEnabled = ev.getAuctionEnabled();
                auctionStatus = ev.getAuctionStatus() != null ? ev.getAuctionStatus().name() : null;
            } catch (Exception ignored) {
                // Lazy proxy fallback: derive from config status below
            }
        }
        if (evStatus == null && cfg != null && cfg.getStatus() != null) {
            evStatus = switch (cfg.getStatus()) {
                case LIVE -> "LIVE";
                case COMPLETED -> "COMPLETED";
                case CANCELLED -> "CANCELLED";
                case ACTIVE, DRAFT -> "REGISTRATION_CLOSED";
            };
        }
        SportsEventResponse.ScheduleSummary summary = SportsEventResponse.ScheduleSummary.builder()
                .scheduleConfigured(cfg != null)
                .configId(cfg != null ? cfg.getId() : null)
                .configStatus(cfg != null && cfg.getStatus() != null ? cfg.getStatus().name() : null)
                .totalMatches(bd != null ? bd.totalMatches() : 0)
                .draftMatches(bd != null ? bd.draftMatches() : 0)
                .scheduledMatches(bd != null ? bd.scheduledMatches() : 0)
                .liveMatches(bd != null ? bd.liveMatches() : 0)
                .completedMatches(bd != null ? bd.completedMatches() : 0)
                .nextMatchAt(bd != null ? bd.nextMatchAt() : null)
                .build();
        return computeOperationalPhase(evStatus, auctionEnabled, auctionStatus, summary);
    }

    @Transactional(readOnly = true)
    public void enrichEventResponses(Collection<SportsEventResponse> responses) {
        if (responses == null || responses.isEmpty()) return;
        List<Long> ids = responses.stream()
                .filter(Objects::nonNull)
                .map(SportsEventResponse::getId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        Map<Long, SportsEventResponse.ScheduleSummary> summaries = summarizeByEventIds(ids);
        for (SportsEventResponse r : responses) {
            if (r == null || r.getId() == null) continue;
            SportsEventResponse.ScheduleSummary s = summaries.getOrDefault(
                    r.getId(),
                    SportsEventResponse.ScheduleSummary.builder().scheduleConfigured(false).build()
            );
            r.setScheduleSummary(s);
            r.setOperationalPhase(computeOperationalPhase(
                    r.getStatus(), r.getAuctionEnabled(), r.getAuctionStatus(), s
            ));
        }
    }

    @Transactional(readOnly = true)
    public void enrichTournamentResponses(Collection<SportsTournamentResponse> tournaments) {
        if (tournaments == null || tournaments.isEmpty()) return;
        List<SportsEventResponse> nested = new ArrayList<>();
        for (SportsTournamentResponse t : tournaments) {
            if (t != null && t.getSportsEvents() != null) {
                nested.addAll(t.getSportsEvents());
            }
        }
        enrichEventResponses(nested);
    }

    private MatchBreakdown parseBreakdownRow(Object[] row) {
        long total = row[1] instanceof Number n ? n.longValue() : 0L;
        long draft = row[2] instanceof Number n ? n.longValue() : 0L;
        long scheduled = row[3] instanceof Number n ? n.longValue() : 0L;
        long live = row[4] instanceof Number n ? n.longValue() : 0L;
        long completed = row[5] instanceof Number n ? n.longValue() : 0L;
        LocalDateTime nextMatchAt = row[6] instanceof LocalDateTime dt ? dt : null;
        return new MatchBreakdown(total, draft, scheduled, live, completed, nextMatchAt);
    }
}
