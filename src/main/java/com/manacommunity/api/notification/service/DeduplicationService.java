package com.manacommunity.api.notification.service;
import com.manacommunity.api.notification.entity.NotificationOutbox;
import com.manacommunity.api.notification.repository.NotificationOutboxRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.HexFormat;
@Slf4j
@Service
@RequiredArgsConstructor
public class DeduplicationService {
    private static final int DEDUP_WINDOW_MINUTES = 5;
    private final NotificationOutboxRepository outboxRepository;
    public String computeContentHash(String templateCode, Long recipientId, String dataJson) {
        try {
            String input = templateCode + "|" + recipientId + "|" + (dataJson != null ? dataJson : "");
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            return null;
        }
    }
    public boolean isDuplicate(String deduplicationKey, String contentHash, Long recipientId) {
        if (deduplicationKey != null) {
            if (outboxRepository.findByDeduplicationKey(deduplicationKey).isPresent()) {
                log.debug("Dedup suppressed by key: {}", deduplicationKey);
                return true;
            }
        }
        return false;
    }
}
