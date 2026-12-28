package com.manacommunity.api.sportsops.service;

import com.manacommunity.api.sportsops.entity.OpenPlayParticipant;
import com.manacommunity.api.sportsops.entity.OpenPlaySession;
import com.manacommunity.api.sportsops.repository.OpenPlayParticipantRepository;
import com.manacommunity.api.sportsops.repository.OpenPlaySessionRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class OpenPlayService {
    private final OpenPlaySessionRepository sessionRepo;
    private final OpenPlayParticipantRepository participantRepo;

    @Autowired(required = false)
    private AppUserRepository userRepository;

    public List<OpenPlaySession> listOpen(Long communityId) {
        return sessionRepo.findByCommunityIdAndStatus(communityId, "OPEN");
    }

    /**
     * Cross-community Open Play discovery for standalone users and players from
     * other communities. Returns only OPEN sessions (no participant PII).
     */
    @Transactional(readOnly = true)
    public List<OpenPlaySession> listPublicOpen(String sport, String skillLevel) {
        String sportFilter = sport == null ? "" : sport.trim().toLowerCase(java.util.Locale.ROOT);
        String skillFilter = skillLevel == null ? "" : skillLevel.trim().toLowerCase(java.util.Locale.ROOT);
        return sessionRepo.findByStatusOrderBySessionDateAscStartTimeAsc("OPEN").stream()
                .filter(s -> Boolean.TRUE.equals(s.getAllowExternalPlayers()))
                .filter(s -> sportFilter.isEmpty() || (s.getSport() != null
                        && s.getSport().toLowerCase(java.util.Locale.ROOT).contains(sportFilter)))
                .filter(s -> skillFilter.isEmpty() || (s.getSkillLevel() != null
                        && s.getSkillLevel().toLowerCase(java.util.Locale.ROOT).contains(skillFilter)))
                .toList();
    }

    public List<OpenPlaySession> listAll(Long communityId) {
        return sessionRepo.findByCommunityId(communityId);
    }

    @Transactional
    public OpenPlaySession create(OpenPlaySession session) {
        return sessionRepo.save(session);
    }

    @Transactional
    public OpenPlayParticipant join(Long communityId, Long sessionId, Long userId) {
        OpenPlaySession session = sessionRepo.findByIdForUpdate(sessionId)
            .filter(s -> "OPEN".equals(s.getStatus()))
            .filter(s -> (communityId != null && communityId.equals(s.getCommunityId()))
                    || Boolean.TRUE.equals(s.getAllowExternalPlayers()))
            .orElseThrow(() -> new IllegalArgumentException("Session not available"));
        int count = participantRepo.countBySessionIdAndStatus(sessionId, "JOINED");
        if (count >= session.getMaxPlayers()) {
            throw new IllegalStateException("Session is full");
        }
        var existingOpt = participantRepo.findBySessionIdAndUserId(sessionId, userId);
        if (existingOpt.isPresent() && !"CANCELLED".equalsIgnoreCase(existingOpt.get().getStatus())) {
            throw new IllegalStateException("Already joined");
        }
        boolean isExternalCaller = communityId == null || !communityId.equals(session.getCommunityId());
        if (isExternalCaller && session.getMaxExternalPlayers() != null) {
            if (session.getMaxExternalPlayers() <= 0) {
                throw new IllegalStateException("External player slots are full");
            }
            if (countExternalActive(session) >= session.getMaxExternalPlayers()) {
                throw new IllegalStateException("External player slots are full");
            }
        }
        OpenPlayParticipant p = existingOpt.orElseGet(OpenPlayParticipant::new);
        p.setSessionId(sessionId);
        p.setUserId(userId);
        p.setStatus("JOINED");
        p.setWaitlistPosition(null);
        p.setIsExternal(isExternalCaller);
        if (isExternalCaller) {
            issueGatePass(p, session);
        } else {
            p.setGatePassCode(null);
            p.setGatePassExpiresAt(null);
        }
        return participantRepo.save(p);
    }

    /**
     * Enqueues a player onto the Open Play waitlist when active or external slots are full.
     */
    @Transactional
    public OpenPlayParticipant joinWaitlist(Long communityId, Long sessionId, Long userId) {
        OpenPlaySession session = sessionRepo.findByIdForUpdate(sessionId)
            .filter(s -> "OPEN".equals(s.getStatus()))
            .filter(s -> (communityId != null && communityId.equals(s.getCommunityId()))
                    || Boolean.TRUE.equals(s.getAllowExternalPlayers()))
            .orElseThrow(() -> new IllegalArgumentException("Session not available"));
        var existingOpt = participantRepo.findBySessionIdAndUserId(sessionId, userId);
        if (existingOpt.isPresent() && !"CANCELLED".equalsIgnoreCase(existingOpt.get().getStatus())) {
            throw new IllegalStateException("Already joined or waitlisted");
        }
        boolean isExternalCaller = communityId == null || !communityId.equals(session.getCommunityId());
        List<OpenPlayParticipant> waitlisted =
                participantRepo.findBySessionIdAndStatusOrderByWaitlistPositionAsc(sessionId, "WAITLISTED");
        int nextPos = waitlisted.stream()
                .map(OpenPlayParticipant::getWaitlistPosition)
                .filter(Objects::nonNull)
                .max(Integer::compareTo)
                .orElse(0) + 1;
        OpenPlayParticipant p = existingOpt.orElseGet(OpenPlayParticipant::new);
        p.setSessionId(sessionId);
        p.setUserId(userId);
        p.setStatus("WAITLISTED");
        p.setIsExternal(isExternalCaller);
        p.setWaitlistPosition(nextPos);
        p.setGatePassCode(null);
        p.setGatePassExpiresAt(null);
        return participantRepo.save(p);
    }

    /**
     * Removes a participant from an Open Play session and promotes the next eligible
     * waitlisted player (respecting {@code maxExternalPlayers} and issuing a gate pass
     * when promoting an external player).
     */
    @Transactional
    public OpenPlayParticipant leaveAndPromote(Long sessionId, Long userId) {
        OpenPlaySession session = sessionRepo.findByIdForUpdate(sessionId)
            .orElseThrow(() -> new IllegalArgumentException("Session not found"));
        OpenPlayParticipant target = participantRepo.findBySessionIdAndUserId(sessionId, userId)
            .orElseThrow(() -> new IllegalArgumentException("Participant not found in session"));
        boolean wasJoined = "JOINED".equalsIgnoreCase(target.getStatus());
        target.setStatus("CANCELLED");
        target.setGatePassCode(null);
        target.setGatePassExpiresAt(null);
        target.setWaitlistPosition(null);
        participantRepo.save(target);

        if (!wasJoined) {
            return null;
        }
        long externalActive = countExternalActive(session);
        List<OpenPlayParticipant> waitlisted =
                participantRepo.findBySessionIdAndStatusOrderByWaitlistPositionAsc(sessionId, "WAITLISTED");
        for (OpenPlayParticipant candidate : waitlisted) {
            boolean candExternal = Boolean.TRUE.equals(candidate.getIsExternal());
            if (candExternal && session.getMaxExternalPlayers() != null
                    && externalActive >= session.getMaxExternalPlayers()) {
                continue;
            }
            candidate.setStatus("JOINED");
            candidate.setWaitlistPosition(null);
            if (candExternal) {
                issueGatePass(candidate, session);
            }
            return participantRepo.save(candidate);
        }
        return null;
    }

    private long countExternalActive(OpenPlaySession session) {
        List<OpenPlayParticipant> existing = participantRepo.findBySessionId(session.getId()).stream()
                .filter(p -> p.getStatus() == null || "JOINED".equalsIgnoreCase(p.getStatus()))
                .toList();
        if (userRepository == null) {
            return existing.stream().filter(p -> Boolean.TRUE.equals(p.getIsExternal())).count();
        }
        List<Long> existingUserIds = existing.stream()
                .map(OpenPlayParticipant::getUserId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (existingUserIds.isEmpty()) return 0;
        return userRepository.findAllById(existingUserIds).stream()
                .filter(u -> isExternalUser(u, session.getCommunityId()))
                .count();
    }

    private static void issueGatePass(OpenPlayParticipant p, OpenPlaySession session) {
        String code = "OP-" + java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(java.util.Locale.ROOT);
        p.setGatePassCode(code);
        java.time.Instant expires;
        if (session.getSessionDate() != null && session.getEndTime() != null) {
            expires = java.time.ZonedDateTime.of(session.getSessionDate(), session.getEndTime(), java.time.ZoneOffset.UTC)
                    .plusHours(1)
                    .toInstant();
        } else {
            expires = java.time.Instant.now().plus(java.time.Duration.ofHours(24));
        }
        p.setGatePassExpiresAt(expires);
    }

    private boolean isExternalUser(AppUser user, Long sessionCommunityId) {
        return user.getCommunity() == null
                || user.getCommunity().getId() == null
                || !sessionCommunityId.equals(user.getCommunity().getId());
    }

    @Transactional
    public OpenPlaySession close(Long communityId, Long sessionId) {
        OpenPlaySession session = sessionRepo.findById(sessionId)
            .filter(s -> s.getCommunityId().equals(communityId))
            .orElseThrow(() -> new IllegalArgumentException("Session not found"));
        session.setStatus("CLOSED");
        return sessionRepo.save(session);
    }

    @Transactional(readOnly = true)
    public List<OpenPlayParticipant> participants(Long communityId, Long sessionId) {
        sessionRepo.findById(sessionId)
            .filter(s -> communityId != null && communityId.equals(s.getCommunityId()))
            .orElseThrow(() -> new IllegalArgumentException("Session not found in community"));
        return participantRepo.findBySessionId(sessionId);
    }

    public List<OpenPlayParticipant> participants(Long sessionId) {
        return participantRepo.findBySessionId(sessionId);
    }
}
