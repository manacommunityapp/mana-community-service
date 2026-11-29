package com.manacommunity.api.staff.service;

import com.manacommunity.api.staff.entity.CheckpointQrToken;
import com.manacommunity.api.staff.repository.CheckpointQrTokenRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class CheckpointQrAttendanceService {

    private final CheckpointQrTokenRepository tokenRepository;

    @Value("${staff.checkpoint.qr.hmac-key:default-dev-key-change-in-prod}")
    private String hmacKey;

    @Transactional
    public CheckpointQrToken getOrCreateDailyToken(Long communityId, Long locationId, String locationName) {
        LocalDate today = LocalDate.now();
        return tokenRepository.findByCommunityIdAndLocationIdAndTokenDate(communityId, locationId, today)
                .orElseGet(() -> {
                    String hash = computeHmac(locationId, today);
                    CheckpointQrToken token = new CheckpointQrToken();
                    token.setCommunityId(communityId);
                    token.setLocationId(locationId);
                    token.setLocationName(locationName);
                    token.setTokenDate(today);
                    token.setTokenHash(hash);
                    return tokenRepository.save(token);
                });
    }

    public boolean validateToken(String tokenHash) {
        LocalDate today = LocalDate.now();
        Optional<CheckpointQrToken> token = tokenRepository.findByTokenHashAndTokenDate(tokenHash, today);
        return token.isPresent();
    }

    private String computeHmac(Long locationId, LocalDate date) {
        try {
            String message = locationId + "|" + date;
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(hmacKey.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] bytes = mac.doFinal(message.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(bytes);
        } catch (Exception e) {
            throw new RuntimeException("HMAC computation failed", e);
        }
    }
}
