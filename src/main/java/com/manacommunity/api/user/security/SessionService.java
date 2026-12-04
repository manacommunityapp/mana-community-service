package com.manacommunity.api.user.security;

import com.manacommunity.api.security.AuditLogService;
import com.manacommunity.api.security.CorrelationIdFilter;
import com.manacommunity.api.security.TokenBlacklistService;
import com.manacommunity.api.user.model.UserSession;
import com.manacommunity.api.user.repository.UserSessionRepository;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Tracks login sessions for security monitoring: records each login (device, browser,
 * IP, time), flags concurrent logins from multiple devices, and closes sessions on
 * logout. Never throws into the auth flow — failures are logged, not propagated.
 */
@Service
@RequiredArgsConstructor
public class SessionService {

    private static final Logger SECURITY = LoggerFactory.getLogger("SECURITY_AUDIT");

    private final UserSessionRepository sessionRepository;
    private final AuditLogService auditLog;

    @Autowired(required = false)
    private TokenBlacklistService tokenBlacklistService;

    @Value("${app.security.jwt.refresh-expiration-ms:604800000}")
    private long refreshExpirationMs = 604_800_000L;

    /** Open a session on successful login; flag MULTIPLE_DEVICE_LOGIN if one is already active. */
    public void startSession(Long userId, String email) {
        startSessionAndReturnId(userId, email);
    }

    /** Opens a session on login/registration and returns the server-generated session ID ({@code sid}). */
    public String startSessionAndReturnId(Long userId, String email) {
        String sessionId = UUID.randomUUID().toString();
        try {
            List<UserSession> active = sessionRepository.findByUserIdAndStatus(userId, UserSession.ACTIVE);
            if (!active.isEmpty()) {
                auditLog.record(AuditLogService.Action.MULTIPLE_DEVICE_LOGIN, userId, email);
            }
            HttpServletRequest req = currentRequest();
            String ua = req != null ? header(req, "User-Agent") : null;
            UserSession session = UserSession.builder()
                    .userId(userId)
                    .sessionId(sessionId)
                    .ipAddress(clientIp(req))
                    .userAgent(truncate(ua, 400))
                    .device(parseDevice(ua))
                    .browser(parseBrowser(ua))
                    .loginAt(LocalDateTime.now())
                    .lastActivityAt(LocalDateTime.now())
                    .status(UserSession.ACTIVE)
                    .correlationId(MDC.get(CorrelationIdFilter.MDC_CORRELATION_ID))
                    .build();
            sessionRepository.save(session);
        } catch (Exception ex) {
            SECURITY.error("Failed to record login session for userId={}: {}", userId, ex.getMessage());
        }
        return sessionId;
    }

    /** Close all active sessions for a user on logout. */
    public void endSession(Long userId) {
        try {
            List<UserSession> active = sessionRepository.findByUserIdAndStatus(userId, UserSession.ACTIVE);
            LocalDateTime now = LocalDateTime.now();
            for (UserSession s : active) {
                s.setStatus(UserSession.LOGGED_OUT);
                s.setLogoutAt(now);
                blacklistSessionSilently(s.getSessionId());
            }
            sessionRepository.saveAll(active);
        } catch (Exception ex) {
            SECURITY.error("Failed to close session for userId={}: {}", userId, ex.getMessage());
        }
    }

    /** Returns active sessions for a user, most recent first. */
    public List<UserSession> getActiveSessionsForUser(Long userId) {
        return sessionRepository.findByUserIdAndStatusOrderByLoginAtDesc(userId, UserSession.ACTIVE);
    }

    /** Revoke a single session owned by this user. */
    public boolean revokeSession(Long userId, Long sessionId) {
        try {
            java.util.Optional<UserSession> opt = sessionRepository.findByIdAndUserId(sessionId, userId);
            if (opt.isPresent()) {
                UserSession s = opt.get();
                s.setStatus(UserSession.LOGGED_OUT);
                s.setLogoutAt(LocalDateTime.now());
                sessionRepository.save(s);
                blacklistSessionSilently(s.getSessionId());
                auditLog.record(AuditLogService.Action.LOGOUT, userId, "Revoked session ID=" + sessionId);
                return true;
            }
        } catch (Exception ex) {
            SECURITY.error("Failed to revoke session id={} for userId={}: {}", sessionId, userId, ex.getMessage());
        }
        return false;
    }

    /** Revoke all other active sessions for a user, keeping only keepSessionId if specified. */
    public int revokeOtherSessions(Long userId, Long keepSessionId) {
        try {
            List<UserSession> active = sessionRepository.findByUserIdAndStatusOrderByLoginAtDesc(userId, UserSession.ACTIVE);
            LocalDateTime now = LocalDateTime.now();
            java.util.List<UserSession> toRevoke = new java.util.ArrayList<>();
            for (UserSession s : active) {
                if (keepSessionId == null || !s.getId().equals(keepSessionId)) {
                    s.setStatus(UserSession.LOGGED_OUT);
                    s.setLogoutAt(now);
                    blacklistSessionSilently(s.getSessionId());
                    toRevoke.add(s);
                }
            }
            if (!toRevoke.isEmpty()) {
                sessionRepository.saveAll(toRevoke);
                auditLog.record(AuditLogService.Action.LOGOUT, userId, "Revoked " + toRevoke.size() + " other active sessions");
            }
            return toRevoke.size();
        } catch (Exception ex) {
            SECURITY.error("Failed to revoke other sessions for userId={}: {}", userId, ex.getMessage());
            return 0;
        }
    }

    private void blacklistSessionSilently(String sessionUuid) {
        if (tokenBlacklistService != null && sessionUuid != null && !sessionUuid.isBlank()) {
            try {
                tokenBlacklistService.blacklistSession(sessionUuid, refreshExpirationMs);
            } catch (Exception ex) {
                SECURITY.warn("Failed to blacklist session sid={}: {}", sessionUuid, ex.getMessage());
            }
        }
    }

    // ── Helpers ──────────────────────────────────────────────────────────────

    private HttpServletRequest currentRequest() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            return attrs.getRequest();
        }
        return null;
    }

    private String header(HttpServletRequest req, String name) {
        String v = req.getHeader(name);
        return (v == null || v.isBlank()) ? null : v;
    }

    private String clientIp(HttpServletRequest req) {
        if (req == null) return null;
        String xff = req.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) return xff.split(",")[0].trim();
        return req.getRemoteAddr();
    }

    private String parseBrowser(String ua) {
        if (ua == null) return "Unknown";
        if (ua.contains("Edg")) return "Edge";
        if (ua.contains("OPR") || ua.contains("Opera")) return "Opera";
        if (ua.contains("Chrome")) return "Chrome";
        if (ua.contains("Firefox")) return "Firefox";
        if (ua.contains("Safari")) return "Safari";
        return "Other";
    }

    private String parseDevice(String ua) {
        if (ua == null) return "Unknown";
        if (ua.contains("Android")) return "Android";
        if (ua.contains("iPhone") || ua.contains("iPad")) return "iOS";
        if (ua.contains("Windows")) return "Windows";
        if (ua.contains("Mac OS") || ua.contains("Macintosh")) return "macOS";
        if (ua.contains("Linux")) return "Linux";
        return "Other";
    }

    private String truncate(String s, int max) {
        if (s == null) return null;
        return s.length() <= max ? s : s.substring(0, max);
    }
}
