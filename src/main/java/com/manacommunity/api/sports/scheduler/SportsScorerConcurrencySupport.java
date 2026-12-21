package com.manacommunity.api.sports.scheduler;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.sports.repository.SportsTournamentMatchRepository;
import com.manacommunity.api.sports.service.SportsScoringAuthorizationService;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Objects;

/**
 * Shared optimistic-version, pessimistic-lock, and scorer fencing-lease protocol
 * used by both cricket and generic live scoring flows.
 */
@Service
@RequiredArgsConstructor
public class SportsScorerConcurrencySupport {

    private static final int DEFAULT_LEASE_TTL_MINUTES = 5;

    private final SportsTournamentMatchRepository matchRepo;
    private final SportsScoringAuthorizationService authService;

    public SportsTournamentMatch lockOrFindMatch(Long matchId) {
        return matchRepo.findByIdForUpdate(matchId)
                .or(() -> matchRepo.findById(matchId))
                .orElseThrow(() -> new ResourceNotFoundException("SportsTournamentMatch", matchId));
    }

    public void validateVersionAndLease(SportsTournamentMatch match,
                                        Long userId,
                                        Long expectedVersion,
                                        Long fencingToken) {
        validateVersionAndLease(match, userId, expectedVersion, fencingToken, true);
    }

    public void validateVersionAndLease(SportsTournamentMatch match,
                                        Long userId,
                                        Long expectedVersion,
                                        Long fencingToken,
                                        boolean requireActiveLease) {
        if (expectedVersion != null && !Objects.equals(expectedVersion, match.getVersion())) {
            throw new OptimisticLockingFailureException(
                    "Stale match version: expected " + expectedVersion + ", actual " + match.getVersion());
        }

        LocalDateTime now = LocalDateTime.now();
        boolean leaseActive = match.getScorerLeaseExpiresAt() != null
                && match.getScorerLeaseExpiresAt().isAfter(now);
        if (leaseActive && match.getScorerUserId() != null
                && !Objects.equals(match.getScorerUserId(), userId)) {
            throw new OptimisticLockingFailureException(
                    "Match scoring lease is currently held by another scorer (userId="
                            + match.getScorerUserId() + ")");
        }

        if (requireActiveLease && (!leaseActive || match.getScorerUserId() == null)) {
            throw new OptimisticLockingFailureException(
                    "An active scorer lease is required to modify live match scores.");
        }

        long activeToken = match.getScorerFencingToken() != null ? match.getScorerFencingToken() : 0L;
        if ((requireActiveLease || leaseActive)
                && (leaseActive || activeToken > 0L)
                && (fencingToken == null || !Objects.equals(fencingToken, activeToken))) {
            throw new OptimisticLockingFailureException(
                    "Missing or stale scorer fencing token: submitted " + fencingToken + ", active " + activeToken);
        }
        if (fencingToken != null && !Objects.equals(fencingToken, activeToken)) {
            throw new OptimisticLockingFailureException(
                    "Invalid scorer fencing token: submitted " + fencingToken + ", active " + activeToken);
        }
    }

    @Transactional
    public ScorerLeaseResponse claimLease(Long matchId, Long userId, boolean forceTakeover, Integer ttlMinutes) {
        // Lock the row before validateScorerForMatch so Hibernate L1 cache never holds an unlocked stale @Version snapshot.
        SportsTournamentMatch match = lockOrFindMatch(matchId);
        if (userId != null) {
            authService.validateScorerForMatch(matchId, userId);
        }
        LocalDateTime now = LocalDateTime.now();
        boolean leaseActive = match.getScorerLeaseExpiresAt() != null
                && match.getScorerLeaseExpiresAt().isAfter(now);

        if (leaseActive && !forceTakeover && match.getScorerUserId() != null
                && !Objects.equals(match.getScorerUserId(), userId)) {
            throw new OptimisticLockingFailureException(
                    "Match scoring lease is currently held by another scorer (userId="
                            + match.getScorerUserId() + "). Explicit takeover is required.");
        }

        int effectiveTtl = (ttlMinutes != null && ttlMinutes > 0 && ttlMinutes <= 60)
                ? ttlMinutes : DEFAULT_LEASE_TTL_MINUTES;
        long nextToken = (match.getScorerFencingToken() != null ? match.getScorerFencingToken() : 0L) + 1L;
        LocalDateTime expiresAt = now.plusMinutes(effectiveTtl);

        match.setScorerUserId(userId);
        match.setScorerFencingToken(nextToken);
        match.setScorerLeaseExpiresAt(expiresAt);
        SportsTournamentMatch saved = matchRepo.saveAndFlush(match);
        long currentVersion = saved != null && saved.getVersion() != null
                ? saved.getVersion() : (match.getVersion() != null ? match.getVersion() : 0L);

        return new ScorerLeaseResponse(matchId, userId, nextToken, currentVersion, expiresAt.toString());
    }

    @Transactional
    public ScorerLeaseResponse heartbeatLease(Long matchId, Long userId, Long fencingToken, Integer ttlMinutes) {
        SportsTournamentMatch match = lockOrFindMatch(matchId);
        if (userId != null) {
            authService.validateScorerForMatch(matchId, userId);
        }
        validateVersionAndLease(match, userId, null, fencingToken, false);
        if (match.getScorerUserId() == null || match.getScorerLeaseExpiresAt() == null
                || !Objects.equals(match.getScorerUserId(), userId) || fencingToken == null) {
            throw new OptimisticLockingFailureException(
                    "No active scorer lease held; claim a scorer lease first.");
        }

        int effectiveTtl = (ttlMinutes != null && ttlMinutes > 0 && ttlMinutes <= 60)
                ? ttlMinutes : DEFAULT_LEASE_TTL_MINUTES;
        LocalDateTime expiresAt = LocalDateTime.now().plusMinutes(effectiveTtl);
        match.setScorerUserId(userId);
        match.setScorerLeaseExpiresAt(expiresAt);
        SportsTournamentMatch saved = matchRepo.saveAndFlush(match);
        long currentVersion = saved != null && saved.getVersion() != null
                ? saved.getVersion() : (match.getVersion() != null ? match.getVersion() : 0L);
        long token = match.getScorerFencingToken() != null ? match.getScorerFencingToken() : 0L;

        return new ScorerLeaseResponse(matchId, userId, token, currentVersion, expiresAt.toString());
    }

    @Transactional
    public void releaseLease(Long matchId, Long userId, Long fencingToken) {
        SportsTournamentMatch match = lockOrFindMatch(matchId);
        if (userId != null) {
            authService.validateScorerForMatch(matchId, userId);
        }
        validateVersionAndLease(match, userId, null, fencingToken, false);

        if (match.getScorerUserId() == null || Objects.equals(match.getScorerUserId(), userId)) {
            match.setScorerUserId(null);
            match.setScorerLeaseExpiresAt(null);
            matchRepo.save(match);
        }
    }

    public record ScorerLeaseResponse(
            Long matchId,
            Long scorerUserId,
            Long fencingToken,
            Long matchVersion,
            String expiresAt
    ) {}
}
