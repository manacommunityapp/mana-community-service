package com.manacommunity.api.security;

import com.manacommunity.api.user.model.AppUser;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.Jwts;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Issues and verifies signed JWT access tokens (HMAC-SHA).
 *
 * <p>The signing secret comes from configuration ({@code app.security.jwt.secret},
 * env-driven in prod) and must be at least 32 bytes for HS256. Tokens carry:
 * <ul>
 *   <li>{@code iss} — issuer ({@code app.security.jwt.issuer})</li>
 *   <li>{@code sub} — the user's email</li>
 *   <li>{@code uid} — the user's database id</li>
 *   <li>{@code role} — the user's role string (comma-separated if multi-role)</li>
 *   <li>{@code roles} — structured list of assigned roles</li>
 *   <li>{@code permissions} — structured list of active permissions</li>
 *   <li>{@code communityId} — ID of the community/tenant if associated</li>
 *   <li>{@code typ} — token type: {@code access} or {@code refresh}</li>
 *   <li>{@code iat}/{@code exp} — issued-at and expiry</li>
 * </ul>
 * Verification checks the signature, the issuer and the expiry on every request.</p>
 *
 * <p>Two token kinds are issued:
 * a short-lived <b>access</b> token used as the {@code Bearer} credential on every API
 * call, and a long-lived <b>refresh</b> token the client exchanges (via {@code /api/auth/refresh})
 * for a fresh pair when the access token expires. Every token carries a unique {@code jti}
 * (JWT ID) claim so it can be explicitly invalidated in the {@code TokenBlacklistService}
 * on logout, even before expiry.</p>
 */
@Slf4j
@Component
public class JwtTokenProvider {

    /** Token-type claim name + values. */
    public static final String TYPE_CLAIM = "typ";
    public static final String TYPE_ACCESS = "access";
    public static final String TYPE_REFRESH = "refresh";

    private final SecretKey key;
    private final long expirationMs;
    private final long refreshExpirationMs;
    private final String issuer;
    private final String audience;

    private static final String INSECURE_DEFAULT_PREFIX = "dev-only-insecure-secret";

    public JwtTokenProvider(
            @Value("${app.security.jwt.secret}") String secret,
            @Value("${app.security.jwt.expiration-ms:900000}") long expirationMs,
            @Value("${app.security.jwt.refresh-expiration-ms:604800000}") long refreshExpirationMs,
            @Value("${app.security.jwt.issuer:mana-community}") String issuer,
            @Value("${app.security.jwt.audience:mana-api}") String audience,
            @Value("${app.security.mock-auth-enabled:false}") boolean mockAuthEnabled) {

        byte[] keyBytes = secret == null ? new byte[0] : secret.getBytes(StandardCharsets.UTF_8);
        if (keyBytes.length < 32) {
            throw new IllegalStateException(
                    "app.security.jwt.secret must be at least 32 characters (256 bits) for HS256.");
        }
        if (!mockAuthEnabled && secret.startsWith(INSECURE_DEFAULT_PREFIX)) {
            throw new IllegalStateException(
                    "The default dev JWT secret must not be used outside of local development. "
                    + "Set the JWT_SECRET environment variable to a unique, random value.");
        }
        this.key = io.jsonwebtoken.security.Keys.hmacShaKeyFor(keyBytes);
        this.expirationMs = expirationMs;
        this.refreshExpirationMs = refreshExpirationMs;
        this.issuer = issuer;
        this.audience = audience;
    }

    /** Mints a signed, short-lived <b>access</b> token (the API Bearer credential). */
    public String generateToken(AppUser user) {
        return generateToken(user, java.util.Collections.emptyList());
    }

    /** Mints a signed, short-lived <b>access</b> token with explicit permissions. */
    public String generateToken(AppUser user, List<String> permissions) {
        Long defaultCommunity = user.getCommunity() != null ? user.getCommunity().getId() : null;
        return build(user, TYPE_ACCESS, expirationMs, permissions, defaultCommunity, null, null, null);
    }

    /** Mints a signed, short-lived <b>access</b> token scoped to a specific community and persona roles. */
    public String generateTokenForCommunity(AppUser user, Long communityId, List<String> scopedRoles, List<String> permissions) {
        return build(user, TYPE_ACCESS, expirationMs, permissions, communityId, null, null, scopedRoles);
    }

    /** Mints a signed, short-lived <b>access</b> token scoped to community, tower, flat, and persona roles. */
    public String generateTokenForContext(AppUser user, Long communityId, Long towerId, Long flatId,
                                          List<String> scopedRoles, List<String> permissions) {
        return build(user, TYPE_ACCESS, expirationMs, permissions, communityId, towerId, flatId, scopedRoles, null);
    }

    /** Mints a signed, short-lived <b>access</b> token bound to a specific server session ID ({@code sid}). */
    public String generateTokenForContext(AppUser user, Long communityId, Long towerId, Long flatId,
                                          List<String> scopedRoles, List<String> permissions, String sessionId) {
        return build(user, TYPE_ACCESS, expirationMs, permissions, communityId, towerId, flatId, scopedRoles, sessionId);
    }

    /** Mints a signed, long-lived <b>refresh</b> token (exchanged at {@code /api/auth/refresh}). */
    public String generateRefreshToken(AppUser user) {
        Long defaultCommunity = user.getCommunity() != null ? user.getCommunity().getId() : null;
        return build(user, TYPE_REFRESH, refreshExpirationMs, null, defaultCommunity, null, null, null, null);
    }

    /** Mints a community-scoped refresh token. */
    public String generateRefreshTokenForCommunity(AppUser user, Long communityId, List<String> scopedRoles) {
        return build(user, TYPE_REFRESH, refreshExpirationMs, null, communityId, null, null, scopedRoles, null);
    }

    /** Mints a unit-scoped refresh token carrying community, tower, and flat context. */
    public String generateRefreshTokenForContext(AppUser user, Long communityId, Long towerId, Long flatId,
                                                 List<String> scopedRoles) {
        return build(user, TYPE_REFRESH, refreshExpirationMs, null, communityId, towerId, flatId, scopedRoles, null);
    }

    /** Mints a unit-scoped refresh token bound to a specific server session ID ({@code sid}). */
    public String generateRefreshTokenForContext(AppUser user, Long communityId, Long towerId, Long flatId,
                                                 List<String> scopedRoles, String sessionId) {
        return build(user, TYPE_REFRESH, refreshExpirationMs, null, communityId, towerId, flatId, scopedRoles, sessionId);
    }

    private String build(AppUser user, String type, long ttlMs, List<String> permissions,
                         Long overrideCommunityId, Long towerId, Long flatId, List<String> overrideRoles) {
        return build(user, type, ttlMs, permissions, overrideCommunityId, towerId, flatId, overrideRoles, null);
    }

    private String build(AppUser user, String type, long ttlMs, List<String> permissions,
                         Long overrideCommunityId, Long towerId, Long flatId, List<String> overrideRoles,
                         String sessionId) {
        Instant now = Instant.now();

        List<String> rolesList;
        String roleClaim;
        if (overrideRoles != null && !overrideRoles.isEmpty()) {
            rolesList = overrideRoles.stream()
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .distinct()
                    .collect(Collectors.toList());
            roleClaim = String.join(",", rolesList);
        } else {
            rolesList = (user.getRole() == null || user.getRole().isBlank())
                    ? java.util.Collections.emptyList()
                    : java.util.Arrays.stream(user.getRole().split(","))
                            .map(String::trim)
                            .filter(s -> !s.isEmpty())
                            .distinct()
                            .collect(Collectors.toList());
            roleClaim = user.getRole();
        }

        Long communityId = overrideCommunityId != null
                ? overrideCommunityId
                : (user.getCommunity() != null ? user.getCommunity().getId() : null);

        var builder = Jwts.builder()
                .id(UUID.randomUUID().toString()) // jti — unique token ID for blacklisting
                .issuer(issuer)
                .audience().add(audience).and()
                .subject(user.getEmail())
                .claim("uid", user.getId())
                .claim("role", roleClaim)
                .claim("roles", rolesList)
                .claim(TYPE_CLAIM, type)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusMillis(ttlMs)));

        if (communityId != null) {
            builder.claim("communityId", communityId);
        }
        if (towerId != null) {
            builder.claim("towerId", towerId);
        }
        if (flatId != null) {
            builder.claim("flatId", flatId);
        }

        // Deliberately NOT embedding the permissions list as a claim: nothing ever reads
        // it back (JwtAuthenticationFilter recomputes effective permissions fresh from the
        // DB/role tables on every request via RolePermissionService, and the frontend gets
        // permissions from /users/me, never by decoding the JWT). A user with many granular
        // permissions (e.g. a full ADMIN role) could push the serialized access_token cookie
        // past the ~4096-byte per-cookie limit browsers enforce, causing it to be silently
        // dropped after a successful login -- so login always "succeeds" but every request
        // right after comes back unauthenticated. See JwtAuthenticationFilter#setAuthentication.
        if (sessionId != null && !sessionId.isBlank()) {
            builder.claim("sid", sessionId);
        }

        return builder.signWith(key) // HS256 — algorithm inferred from key size
                .compact();
    }

    /** True when the token's signature, issuer and expiry all check out. */
    public boolean validateToken(String token) {
        try {
            parse(token);
            return true;
        } catch (JwtException | IllegalArgumentException ex) {
            log.debug("JWT validation failed: {}", ex.getMessage());
            return false;
        }
    }

    /** True when the token is valid AND an <b>access</b> token (rejects refresh tokens as Bearer). */
    public boolean isAccessToken(String token) {
        try {
            return !TYPE_REFRESH.equals(getTokenType(token));
        } catch (JwtException | IllegalArgumentException ex) {
            return false;
        }
    }

    /** True when the token is valid AND a <b>refresh</b> token. */
    public boolean isRefreshToken(String token) {
        try {
            return TYPE_REFRESH.equals(getTokenType(token));
        } catch (JwtException | IllegalArgumentException ex) {
            return false;
        }
    }

    /** The {@code typ} claim ({@code access}/{@code refresh}), or null when absent (legacy tokens). */
    public String getTokenType(String token) {
        Object typ = parse(token).getPayload().get(TYPE_CLAIM);
        return typ == null ? null : typ.toString();
    }

    /** The authenticated user's id, or null if the {@code uid} claim is absent/invalid. */
    public Long getUserId(String token) {
        Object uid = parse(token).getPayload().get("uid");
        return uid instanceof Number n ? n.longValue() : null;
    }

    /** The community ID if present in claims, or null. */
    public Long getCommunityId(String token) {
        Object cid = parse(token).getPayload().get("communityId");
        return cid instanceof Number n ? n.longValue() : null;
    }

    /** The tower ID if present in claims, or null. */
    public Long getTowerId(String token) {
        Object tid = parse(token).getPayload().get("towerId");
        return tid instanceof Number n ? n.longValue() : null;
    }

    /** The flat ID if present in claims, or null. */
    public Long getFlatId(String token) {
        Object fid = parse(token).getPayload().get("flatId");
        return fid instanceof Number n ? n.longValue() : null;
    }

    public String getEmail(String token) {
        return parse(token).getPayload().getSubject();
    }

    /**
     * Returns the list of roles embedded in the token.
     * Reads the structured {@code roles} array claim (new tokens); falls back to splitting
     * the legacy {@code role} comma-string claim for tokens issued before this change.
     */
    @SuppressWarnings("unchecked")
    public List<String> getRoles(String token) {
        Claims payload = parse(token).getPayload();
        Object rolesObj = payload.get("roles");
        if (rolesObj instanceof List<?> list && !list.isEmpty()) {
            return list.stream()
                    .filter(o -> o instanceof String)
                    .map(o -> ((String) o).trim().toUpperCase())
                    .filter(s -> !s.isEmpty())
                    .distinct()
                    .collect(Collectors.toList());
        }
        // Fallback: split the legacy "role" comma-string claim.
        Object roleObj = payload.get("role");
        if (roleObj instanceof String roleStr && !roleStr.isBlank()) {
            return java.util.Arrays.stream(roleStr.split(","))
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .distinct()
                    .collect(Collectors.toList());
        }
        return java.util.Collections.emptyList();
    }

    /**
     * Returns the list of permissions embedded in the token if available.
     */
    @SuppressWarnings("unchecked")
    public List<String> getPermissions(String token) {
        Claims payload = parse(token).getPayload();
        Object permsObj = payload.get("permissions");
        if (permsObj instanceof List<?> list && !list.isEmpty()) {
            return list.stream()
                    .filter(o -> o instanceof String)
                    .map(o -> ((String) o).trim())
                    .filter(s -> !s.isEmpty())
                    .distinct()
                    .collect(Collectors.toList());
        }
        return java.util.Collections.emptyList();
    }

    /**
     * Returns the {@code jti} (JWT ID) claim — the unique identifier stamped on every
     * token at issuance. Used by {@code TokenBlacklistService} to invalidate a specific token.
     */
    public String getJti(String token) {
        return parse(token).getPayload().getId();
    }

    /** Returns the opaque server session ID ({@code sid}) claim when present, or {@code null}. */
    public String getSessionId(String token) {
        Object sid = parse(token).getPayload().get("sid");
        return sid == null ? null : sid.toString();
    }

    /**
     * Returns the absolute expiry of the token as epoch-milliseconds.
     * Used by {@code TokenBlacklistService} to set the correct TTL for the blacklist entry.
     */
    public long getExpiryMs(String token) {
        Date exp = parse(token).getPayload().getExpiration();
        return exp != null ? exp.getTime() : 0L;
    }

    /**
     * Returns the {@code iat} (issued-at) timestamp of the token, or {@code null} if absent.
     */
    public Date getIssuedAt(String token) {
        return parse(token).getPayload().getIssuedAt();
    }

    /**
     * Returns {@code true} when the token was issued strictly before {@code invalidatedBefore}
     * (truncated to whole seconds to match JWT numeric-date second granularity).
     */
    public boolean isIssuedBefore(String token, LocalDateTime invalidatedBefore) {
        if (invalidatedBefore == null) return false;
        Date issuedAt = getIssuedAt(token);
        if (issuedAt == null) return false;
        Instant invalidatedSec = invalidatedBefore.atZone(ZoneId.systemDefault())
                .toInstant().truncatedTo(ChronoUnit.SECONDS);
        return issuedAt.toInstant().isBefore(invalidatedSec);
    }

    private Jws<Claims> parse(String token) {
        return Jwts.parser()
                .requireIssuer(issuer)
                .requireAudience(audience)
                .verifyWith(key)
                .build()
                .parseSignedClaims(token);
    }
}
