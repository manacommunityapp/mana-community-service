package com.manacommunity.api.safety.rounds;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.safety.dto.PatrolCheckpointResponse;
import com.manacommunity.api.safety.service.PatrolService;
import com.manacommunity.api.security.CommunityStaff;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class PatrolRoundService {

    static final String ACTIVE = "IN_PROGRESS";
    private static final String DEFAULT_ROUTE = "Patrol round";

    private final PatrolRoundRepository rounds;
    private final PatrolRoundStopRepository stops;
    private final PatrolService patrolService;

    @Transactional(readOnly = true)
    public List<Map<String, Object>> list(AppUser user, LocalDate date) {
        CommunityStaff.require(user);
        Long communityId = CommunityStaff.communityOf(user);
        List<PatrolRound> found = date == null
                ? rounds.findTop100ByCommunityIdOrderByStartTimeDesc(communityId)
                : rounds.findByCommunityIdAndStartTimeBetweenOrderByStartTimeDesc(
                        communityId, date.atStartOfDay(), date.plusDays(1).atStartOfDay());
        return found.stream().map(this::webView).toList();
    }

    @Transactional
    public Map<String, Object> startForWeb(AppUser user, Long guardId, String routeName) {
        CommunityStaff.require(user);
        PatrolRound round = newRound(user, routeName);
        if (guardId != null) {
            round.setGuardId(guardId);
        }
        return webView(rounds.save(round));
    }

    @Transactional
    public Map<String, Object> logCheckpoint(AppUser user, Long roundId, String name, Double latitude,
                                             Double longitude, String notes) {
        if (name == null || name.isBlank()) {
            throw new InvalidInputException("Checkpoint name is required.");
        }
        PatrolRound round = active(user, roundId);
        stops.save(PatrolRoundStop.builder().roundId(round.getId()).checkpointName(name.trim()).status("COMPLETED")
                .latitude(latitude).longitude(longitude).notes(notes).loggedAt(LocalDateTime.now()).build());
        return webView(round);
    }

    @Transactional
    public Map<String, Object> complete(AppUser user, Long roundId, String summary) {
        PatrolRound round = active(user, roundId);
        round.setStatus("COMPLETED");
        round.setEndTime(LocalDateTime.now());
        round.setSummary(summary);
        return webView(rounds.save(round));
    }

    /** The guard's round in progress for the mobile app; an empty session when there is none. */
    @Transactional(readOnly = true)
    public Map<String, Object> currentSession(AppUser guard) {
        return current(guard).map(round -> mobileView(guard, round)).orElseGet(() -> {
            Map<String, Object> empty = new LinkedHashMap<>();
            empty.put("id", 0);
            empty.put("startedAt", "");
            empty.put("checkpoints", List.of());
            empty.put("guardName", guard.getFullName());
            return empty;
        });
    }

    @Transactional
    public Map<String, Object> startSession(AppUser guard) {
        CommunityStaff.require(guard);
        PatrolRound round = current(guard).orElseGet(() -> rounds.save(newRound(guard, DEFAULT_ROUTE)));
        return mobileView(guard, round);
    }

    @Transactional
    public void skip(AppUser guard, Long checkpointId) {
        PatrolRound round = current(guard)
                .orElseThrow(() -> new InvalidInputException("Start a patrol before skipping a checkpoint."));
        record(guard, round, checkpointId, "SKIPPED");
    }

    /** Notes a scanned checkpoint against the guard's round, if one is running. */
    @Transactional
    public void recordScan(AppUser guard, Long checkpointId) {
        current(guard).ifPresent(round -> record(guard, round, checkpointId, "COMPLETED"));
    }

    private void record(AppUser guard, PatrolRound round, Long checkpointId, String status) {
        PatrolCheckpointResponse checkpoint = checkpoints(guard).stream()
                .filter(c -> c.getId().equals(checkpointId))
                .findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("PatrolCheckpoint", checkpointId));
        stops.save(PatrolRoundStop.builder().roundId(round.getId()).checkpointId(checkpointId)
                .checkpointName(checkpoint.getName()).status(status).loggedAt(LocalDateTime.now()).build());
    }

    private Optional<PatrolRound> current(AppUser guard) {
        return rounds.findFirstByGuardIdAndStatusOrderByStartTimeDesc(guard.getId(), ACTIVE);
    }

    private PatrolRound newRound(AppUser user, String routeName) {
        return PatrolRound.builder()
                .communityId(CommunityStaff.communityOf(user))
                .guardId(user.getId())
                .guardName(user.getFullName())
                .routeName(routeName == null || routeName.isBlank() ? DEFAULT_ROUTE : routeName.trim())
                .startTime(LocalDateTime.now())
                .status(ACTIVE)
                .build();
    }

    private PatrolRound active(AppUser user, Long roundId) {
        CommunityStaff.require(user);
        Long communityId = CommunityStaff.communityOf(user);
        PatrolRound round = rounds.findById(roundId)
                .filter(r -> communityId.equals(r.getCommunityId()))
                .orElseThrow(() -> new ResourceNotFoundException("PatrolRound", roundId));
        if (!ACTIVE.equals(round.getStatus())) {
            throw new InvalidInputException("This patrol has already ended.");
        }
        return round;
    }

    private List<PatrolCheckpointResponse> checkpoints(AppUser guard) {
        return patrolService.getCheckpoints(CommunityStaff.communityOf(guard));
    }

    private Map<String, Object> webView(PatrolRound round) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", round.getId());
        m.put("communityId", round.getCommunityId());
        m.put("guardId", round.getGuardId());
        m.put("guardName", round.getGuardName());
        m.put("routeName", round.getRouteName());
        m.put("startTime", round.getStartTime());
        m.put("endTime", round.getEndTime());
        m.put("status", round.getStatus());
        m.put("checkpoints", stops.findByRoundIdOrderByLoggedAtAsc(round.getId()).stream().map(stop -> {
            Map<String, Object> c = new LinkedHashMap<>();
            c.put("id", stop.getId());
            c.put("patrolId", stop.getRoundId());
            c.put("checkpointName", stop.getCheckpointName());
            c.put("notes", stop.getNotes());
            c.put("loggedAt", stop.getLoggedAt());
            return c;
        }).toList());
        m.put("summary", round.getSummary());
        m.put("createdAt", round.getStartTime());
        return m;
    }

    private Map<String, Object> mobileView(AppUser guard, PatrolRound round) {
        Map<Long, PatrolRoundStop> visited = new LinkedHashMap<>();
        stops.findByRoundIdOrderByLoggedAtAsc(round.getId()).stream()
                .filter(s -> s.getCheckpointId() != null)
                .forEach(s -> visited.put(s.getCheckpointId(), s));
        List<Map<String, Object>> items = new ArrayList<>();
        checkpoints(guard).stream()
                .sorted(Comparator.comparing(
                        (PatrolCheckpointResponse c) -> c.getSequenceOrder() == null ? Integer.MAX_VALUE : c.getSequenceOrder()))
                .forEach(c -> {
                    PatrolRoundStop stop = visited.get(c.getId());
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("id", c.getId());
                    item.put("name", c.getName());
                    item.put("location", c.getLocation());
                    item.put("order", c.getSequenceOrder());
                    item.put("scannedAt", stop == null ? null : stop.getLoggedAt());
                    item.put("status", stop == null ? "PENDING" : stop.getStatus());
                    items.add(item);
                });
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", round.getId());
        m.put("startedAt", round.getStartTime());
        m.put("endedAt", round.getEndTime());
        m.put("checkpoints", items);
        m.put("guardName", round.getGuardName());
        return m;
    }
}
