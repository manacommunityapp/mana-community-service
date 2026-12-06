package com.manacommunity.api.gate.ops;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ServiceDegradedException;
import com.manacommunity.api.security.CommunityStaff;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;

/**
 * A resident's identity code for the gate. It is signed by the server and changes every five minutes, so a photo of
 * an old one is of no use. Without a configured secret nothing is issued or accepted.
 */
@Service
public class ResidentIdCodeService {

    public static final String SECRET_PROPERTY = "mana.gate.id-secret";
    static final long STEP_SECONDS = 300;
    private static final String PREFIX = "MID1";

    private final byte[] secret;
    private final AppUserRepository users;

    @Autowired
    public ResidentIdCodeService(@Value("${" + SECRET_PROPERTY + ":}") String configuredSecret, AppUserRepository users) {
        this.secret = configuredSecret == null || configuredSecret.isBlank() ? null : configuredSecret.getBytes(StandardCharsets.UTF_8);
        this.users = users;
    }

    public record Issued(String code, Instant expiresAt) {
    }

    public record Verified(Long userId, String fullName, String flatNumber, String tower, String role) {
    }

    public Issued issue(AppUser user, Instant now) {
        long step = now.getEpochSecond() / STEP_SECONDS;
        return new Issued(PREFIX + "." + user.getId() + "." + step + "." + sign(user, step),
                Instant.ofEpochSecond((step + 1) * STEP_SECONDS));
    }

    /** A guard checks a code shown by a resident; the current and the previous five minutes are accepted. */
    public Verified verify(AppUser guard, String code, Instant now) {
        CommunityStaff.require(guard);
        Long communityId = CommunityStaff.communityOf(guard);
        String[] parts = code == null ? new String[0] : code.trim().split("[.]");
        if (parts.length != 4 || !PREFIX.equals(parts[0])) {
            throw new InvalidInputException("This is not a Mana resident code.");
        }
        long userId;
        long step;
        try {
            userId = Long.parseLong(parts[1]);
            step = Long.parseLong(parts[2]);
        } catch (NumberFormatException e) {
            throw new InvalidInputException("This is not a Mana resident code.");
        }
        long current = now.getEpochSecond() / STEP_SECONDS;
        if (step > current || step < current - 1) {
            throw new InvalidInputException("This code has expired. Ask the resident to refresh it.");
        }
        AppUser user = users.findById(userId)
                .filter(u -> u.getCommunity() != null && communityId.equals(u.getCommunity().getId()))
                .filter(u -> !Boolean.FALSE.equals(u.getIsActive()))
                .orElseThrow(() -> new InvalidInputException("This code is not for a resident of this community."));
        byte[] expected = sign(user, step).getBytes(StandardCharsets.UTF_8);
        if (!MessageDigest.isEqual(expected, parts[3].getBytes(StandardCharsets.UTF_8))) {
            throw new InvalidInputException("This code is not genuine.");
        }
        return new Verified(user.getId(), user.getFullName(), user.getFlatNo(), user.getTower(), user.getRole());
    }

    private String sign(AppUser user, long step) {
        if (secret == null) {
            throw new ServiceDegradedException("Resident ID codes are not set up on this server.");
        }
        try {
            Long communityId = user.getCommunity() == null ? null : user.getCommunity().getId();
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            byte[] digest = mac.doFinal((user.getId() + "|" + communityId + "|" + step).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 10);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA256 is unavailable", e);
        }
    }
}
