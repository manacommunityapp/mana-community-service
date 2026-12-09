package com.manacommunity.api.access.biometric;

import com.manacommunity.api.exception.InvalidInputException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.Optional;

/**
 * Issues and verifies HMAC-SHA256 device attestation credentials for kiosk terminals
 * and offline punch replay records.
 */
@Service
@RequiredArgsConstructor
public class KioskAttestationService {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final BiometricKioskDeviceRepository deviceRepository;

    @Transactional
    public BiometricKioskDevice registerDevice(Long communityId, String turnstileIdentifier, String deviceName, Long adminUserId) {
        if (turnstileIdentifier == null || turnstileIdentifier.isBlank() || deviceName == null || deviceName.isBlank()) {
            throw new InvalidInputException("Turnstile identifier and device name are required");
        }
        byte[] secretBytes = new byte[32];
        RANDOM.nextBytes(secretBytes);
        String hmacSecret = HexFormat.of().formatHex(secretBytes);
        String deviceId = "KIOSK-" + turnstileIdentifier.replaceAll("[^A-Za-z0-9_-]", "") + "-" + Long.toHexString(RANDOM.nextLong() & 0xffffffffL).toUpperCase();

        BiometricKioskDevice device = BiometricKioskDevice.builder()
                .deviceId(deviceId)
                .communityId(communityId)
                .turnstileIdentifier(turnstileIdentifier.trim())
                .deviceName(deviceName.trim())
                .hmacSecret(hmacSecret)
                .attestedByUserId(adminUserId)
                .isActive(true)
                .lastSeenAt(LocalDateTime.now())
                .build();
        return deviceRepository.save(device);
    }

    public BiometricKioskDevice verifyAttestedDevice(String deviceId, String turnstileIdentifier, String payloadToSign, String signatureHex) {
        if (deviceId == null || deviceId.isBlank() || signatureHex == null || signatureHex.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Missing kiosk device attestation credentials");
        }
        BiometricKioskDevice device = deviceRepository.findByDeviceIdAndIsActiveTrue(deviceId.trim())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Kiosk device is not attested or was revoked"));
        if (!device.getTurnstileIdentifier().equals(turnstileIdentifier)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Device attestation does not match this turnstile");
        }
        String expected = hmacSha256Hex(device.getHmacSecret(), payloadToSign);
        if (!MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), signatureHex.trim().toLowerCase().getBytes(StandardCharsets.UTF_8))) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid kiosk attestation signature");
        }
        device.setLastSeenAt(LocalDateTime.now());
        deviceRepository.save(device);
        return device;
    }

    public static String hmacSha256Hex(String secret, String message) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] out = mac.doFinal(message.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(out);
        } catch (Exception e) {
            throw new IllegalStateException("HMAC calculation failed", e);
        }
    }

    public static String sha256Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] out = md.digest((input == null ? "" : input).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(out);
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 calculation failed", e);
        }
    }
}
