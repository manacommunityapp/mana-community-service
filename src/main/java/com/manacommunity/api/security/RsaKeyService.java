package com.manacommunity.api.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.exception.ManaCommunityException;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import javax.crypto.Cipher;
import javax.crypto.spec.OAEPParameterSpec;
import javax.crypto.spec.PSource;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.*;
import java.security.spec.MGF1ParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.Set;

/**
 * Service to support client-side asymmetric password encryption using RSA-OAEP SHA-256.
 * Generates an RSA key pair, distributes the public key in PEM format, and decrypts
 * payloads received from browser Web Crypto API.
 *
 * <p>When {@code app.rsa.key-store-path} is set, the key pair is persisted to that
 * directory and reloaded on restart, so the public key cached by browsers remains valid
 * across deployments.
 */
@Service
public class RsaKeyService {

    private static final Logger log = LoggerFactory.getLogger(RsaKeyService.class);
    private static final String ALGORITHM = "RSA";
    private static final int KEY_SIZE = 2048;
    private static final String CIPHER_TRANSFORMATION = "RSA/ECB/OAEPWithSHA-256AndMGF1Padding";
    private static final long MAX_AGE_MS = 5 * 60 * 1000L; // 5 minutes validity

    private static final String PRIVATE_KEY_FILE = "auth-private.pem";
    private static final String PUBLIC_KEY_FILE  = "auth-public.pem";

    @Value("${app.rsa.key-store-path:}")
    private String keyStorePath;

    private KeyPair keyPair;
    private String publicKeyPem;
    private String keyId;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @PostConstruct
    public void init() {
        try {
            if (keyStorePath != null && !keyStorePath.isBlank()) {
                Path dir = Path.of(keyStorePath);
                Path privFile = dir.resolve(PRIVATE_KEY_FILE);
                Path pubFile  = dir.resolve(PUBLIC_KEY_FILE);

                if (Files.exists(privFile) && Files.exists(pubFile)) {
                    if (tryLoadKeyPair(privFile, pubFile)) {
                        log.info("RsaKeyService loaded persisted RSA-{} key pair from {} keyId={}",
                                KEY_SIZE, keyStorePath, keyId);
                        return;
                    }
                    log.warn("Persisted RSA key files in {} are unreadable — generating a new pair", keyStorePath);
                }

                generateKeyPair();
                saveKeyPair(dir, privFile, pubFile);
                log.info("RsaKeyService generated and persisted RSA-{} key pair to {} keyId={}",
                        KEY_SIZE, keyStorePath, keyId);
            } else {
                generateKeyPair();
                log.info("RsaKeyService initialized ephemeral RSA-{} key pair keyId={} " +
                        "(set app.rsa.key-store-path / APP_RSA_KEY_STORE_PATH to persist across restarts)",
                        KEY_SIZE, keyId);
            }
        } catch (Exception e) {
            log.error("Failed to initialize RSA key pair for auth encryption", e);
            throw new IllegalStateException("RSA key generation failed", e);
        }
    }

    // ── key generation ────────────────────────────────────────────────────────

    private void generateKeyPair() throws NoSuchAlgorithmException {
        KeyPairGenerator generator = KeyPairGenerator.getInstance(ALGORITHM);
        generator.initialize(KEY_SIZE, nonBlockingSecureRandom());
        this.keyPair = generator.generateKeyPair();
        this.keyId = "key-" + System.currentTimeMillis();
        this.publicKeyPem = buildPublicKeyPem(keyPair.getPublic());
    }

    /**
     * {@code new SecureRandom()} resolves to a blocking source ({@code NativePRNGBlocking} /
     * {@code /dev/random}) on some Linux hosts, where RSA-2048 key generation can stall for
     * minutes right after boot while the kernel entropy pool is still filling — this bean's
     * startup hang previously made the whole application fail its health check and get
     * rolled back. Request the non-blocking native source explicitly; fall back to the JDK
     * default on platforms (e.g. Windows) that don't register it.
     */
    private static SecureRandom nonBlockingSecureRandom() {
        try {
            return SecureRandom.getInstance("NativePRNGNonBlocking");
        } catch (NoSuchAlgorithmException e) {
            return new SecureRandom();
        }
    }

    // ── persistence ───────────────────────────────────────────────────────────

    private boolean tryLoadKeyPair(Path privFile, Path pubFile) {
        try {
            byte[] privDer = decodePem(Files.readString(privFile, StandardCharsets.UTF_8));
            byte[] pubDer  = decodePem(Files.readString(pubFile,  StandardCharsets.UTF_8));
            KeyFactory kf = KeyFactory.getInstance(ALGORITHM);
            PrivateKey priv = kf.generatePrivate(new PKCS8EncodedKeySpec(privDer));
            PublicKey  pub  = kf.generatePublic(new X509EncodedKeySpec(pubDer));
            this.keyPair      = new KeyPair(pub, priv);
            this.publicKeyPem = buildPublicKeyPem(pub);
            this.keyId        = "key-persisted";
            return true;
        } catch (Exception e) {
            log.debug("Could not load persisted RSA key pair: {}", e.getMessage());
            return false;
        }
    }

    private void saveKeyPair(Path dir, Path privFile, Path pubFile) throws IOException {
        Files.createDirectories(dir);

        String privPem = "-----BEGIN PRIVATE KEY-----\n"
                + wrapBase64(Base64.getEncoder().encodeToString(keyPair.getPrivate().getEncoded()))
                + "-----END PRIVATE KEY-----";
        String pubPem = publicKeyPem;

        Files.writeString(privFile, privPem, StandardCharsets.UTF_8);
        Files.writeString(pubFile,  pubPem,  StandardCharsets.UTF_8);

        // Restrict private key to owner read/write only (best-effort on Linux; no-op on Windows)
        try {
            Set<PosixFilePermission> ownerOnly = PosixFilePermissions.fromString("rw-------");
            Files.setPosixFilePermissions(privFile, ownerOnly);
        } catch (UnsupportedOperationException ignored) {
            // Windows filesystem — POSIX permissions not applicable
        }
    }

    // ── PEM helpers ───────────────────────────────────────────────────────────

    private static String buildPublicKeyPem(PublicKey pub) {
        String base64 = Base64.getEncoder().encodeToString(pub.getEncoded());
        return "-----BEGIN PUBLIC KEY-----\n" + wrapBase64(base64) + "-----END PUBLIC KEY-----";
    }

    private static String wrapBase64(String b64) {
        StringBuilder sb = new StringBuilder();
        int i = 0;
        while (i < b64.length()) {
            sb.append(b64, i, Math.min(i + 64, b64.length())).append('\n');
            i += 64;
        }
        return sb.toString();
    }

    private static byte[] decodePem(String pem) {
        String b64 = pem
                .replaceAll("-----BEGIN [A-Z0-9 ]+-----", "")
                .replaceAll("-----END [A-Z0-9 ]+-----", "")
                .replaceAll("\\s", "");
        return Base64.getDecoder().decode(b64);
    }

    // ── public API ────────────────────────────────────────────────────────────

    public String getPublicKeyPem() {
        return publicKeyPem;
    }

    public String getKeyId() {
        return keyId;
    }

    /**
     * Decrypts an RSA-OAEP SHA-256 encrypted base64 payload.
     * Unpacks JSON format: {"p": "<password>", "t": <timestamp>}
     * Validates timestamp freshness to protect against replay attacks.
     */
    public String decryptPassword(String encryptedBase64) {
        if (encryptedBase64 == null || encryptedBase64.isBlank()) {
            throw new ManaCommunityException("Password payload is empty", HttpStatus.BAD_REQUEST, "INVALID_CREDENTIALS");
        }

        try {
            byte[] cipherBytes = Base64.getDecoder().decode(encryptedBase64.trim());
            Cipher cipher = Cipher.getInstance(CIPHER_TRANSFORMATION);
            OAEPParameterSpec oaepParams = new OAEPParameterSpec(
                    "SHA-256",
                    "MGF1",
                    MGF1ParameterSpec.SHA256,
                    PSource.PSpecified.DEFAULT
            );
            cipher.init(Cipher.DECRYPT_MODE, keyPair.getPrivate(), oaepParams);
            byte[] decrypted = cipher.doFinal(cipherBytes);
            String decryptedStr = new String(decrypted, StandardCharsets.UTF_8);

            // Check if structured JSON with timestamp
            if (decryptedStr.startsWith("{") && decryptedStr.endsWith("}")) {
                try {
                    JsonNode node = objectMapper.readTree(decryptedStr);
                    if (node.has("p")) {
                        if (node.has("t")) {
                            long ts = node.get("t").asLong();
                            long now = System.currentTimeMillis();
                            if (Math.abs(now - ts) > MAX_AGE_MS) {
                                log.warn("Rejected expired login payload timestamp={} now={}", ts, now);
                                throw new ManaCommunityException(
                                        "Authentication request has expired. Please try again.",
                                        HttpStatus.BAD_REQUEST,
                                        "REQUEST_EXPIRED"
                                );
                            }
                        }
                        return node.get("p").asText();
                    }
                } catch (ManaCommunityException mce) {
                    throw mce;
                } catch (Exception ex) {
                    log.debug("Decrypted payload is not JSON with p attribute, returning raw string");
                }
            }

            return decryptedStr;
        } catch (ManaCommunityException mce) {
            throw mce;
        } catch (Exception e) {
            log.error("RSA decryption failed for auth password: {}", e.getMessage());
            throw new ManaCommunityException("Invalid or expired encryption token", HttpStatus.BAD_REQUEST, "DECRYPTION_FAILED");
        }
    }

    // Public helper method for testing encryption with the generated public key
    public byte[] encryptForTesting(byte[] plainBytes) throws Exception {
        Cipher cipher = Cipher.getInstance(CIPHER_TRANSFORMATION);
        OAEPParameterSpec oaepParams = new OAEPParameterSpec(
                "SHA-256",
                "MGF1",
                MGF1ParameterSpec.SHA256,
                PSource.PSpecified.DEFAULT
        );
        cipher.init(Cipher.ENCRYPT_MODE, keyPair.getPublic(), oaepParams);
        return cipher.doFinal(plainBytes);
    }
}
