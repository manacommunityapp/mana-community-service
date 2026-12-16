package com.manacommunity.api.comm.service;

import com.manacommunity.api.comm.entity.CommAttachment;
import com.manacommunity.api.comm.repository.CommAttachmentRepository;
import com.manacommunity.api.exception.InvalidFileUploadException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.media.config.MediaProperties;
import com.manacommunity.api.media.dto.MediaResponse;
import com.manacommunity.api.media.dto.MediaUploadRequest;
import com.manacommunity.api.media.dto.PresignedUploadRequest;
import com.manacommunity.api.media.dto.PresignedUrlResponse;
import com.manacommunity.api.media.entity.MediaModule;
import com.manacommunity.api.media.entity.MediaType;
import com.manacommunity.api.media.service.MediaService;
import com.manacommunity.api.media.service.S3MediaGateway;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Set;
import java.util.UUID;

/**
 * Media processing, validation, malware signature scanning, image compression/thumbnailing,
 * and authorized S3 URL gateway for communication attachments.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CommMediaProcessorService {

    private static final String EICAR_SIGNATURE = "X5O!P%@AP[4\\PZX54(P^)7CC)7}$EICAR";
    private static final Set<String> ALLOWED_MIME_PREFIXES = Set.of(
            "image/", "video/", "audio/", "application/pdf",
            "application/msword", "application/vnd.openxmlformats-officedocument", "text/plain"
    );

    private final MediaService mediaService;
    private final S3MediaGateway s3MediaGateway;
    private final MediaProperties mediaProperties;
    private final CommAttachmentRepository attachmentRepository;
    private final CommEngineService commEngineService;

    public PresignedUrlResponse createPresignedChatUpload(
            Long userId, UUID conversationId, String originalFileName, String mimeType, long fileSize, MediaType mediaType) {
        var conv = commEngineService.getConversation(userId, conversationId);
        validateMimeType(mimeType);

        PresignedUploadRequest req = new PresignedUploadRequest();
        req.setModule(MediaModule.COMMUNITY);
        req.setModuleId("chat-" + conversationId);
        req.setCommunityId(conv.communityId() != null ? conv.communityId() : 1L);
        req.setSubContext("comm-attachments");
        req.setMediaType(mediaType != null ? mediaType : MediaType.DOCUMENT);
        req.setMimeType(mimeType);
        req.setOriginalFileName(originalFileName);
        req.setFileSize(fileSize);

        return mediaService.generatePresignedUploadUrl(req, userId);
    }

    public MediaResponse uploadChatMediaDirect(Long userId, UUID conversationId, MultipartFile file) {
        var conv = commEngineService.getConversation(userId, conversationId);
        try {
            byte[] bytes = file.getBytes();
            if (!isSafeBinaryPayload(bytes)) {
                throw new InvalidFileUploadException("File failed security malware signature check");
            }
        } catch (InvalidFileUploadException ex) {
            throw ex;
        } catch (Exception e) {
            throw new InvalidFileUploadException("Unable to inspect uploaded file");
        }

        MediaUploadRequest req = new MediaUploadRequest();
        req.setModule(MediaModule.COMMUNITY);
        req.setModuleId("chat-" + conversationId);
        req.setCommunityId(conv.communityId() != null ? conv.communityId() : 1L);
        req.setSubContext("comm-attachments");
        return mediaService.uploadMedia(file, req, userId);
    }

    public String getAuthorizedDownloadUrl(Long userId, UUID attachmentId) {
        CommAttachment attachment = attachmentRepository.findById(attachmentId)
                .orElseThrow(() -> new ResourceNotFoundException("CommAttachment", attachmentId.toString()));
        commEngineService.requireActiveMembership(attachment.getConversationId(), userId);

        if ("INFECTED".equalsIgnoreCase(attachment.getScanStatus())) {
            throw new AccessDeniedException("Attachment blocked by malware scanner");
        }

        String key = attachment.getStorageKey();
        if (key != null && !key.startsWith("http")) {
            return s3MediaGateway.presignGet(mediaProperties.getS3().getBucket(), key, Duration.ofMinutes(15));
        }
        return key;
    }

    @Async
    public void processAttachmentAsync(UUID attachmentId, byte[] rawBytes) {
        if (attachmentId == null || rawBytes == null || rawBytes.length == 0) return;
        attachmentRepository.findById(attachmentId).ifPresent(att -> {
            if (!isSafeBinaryPayload(rawBytes)) {
                att.setScanStatus("INFECTED");
                attachmentRepository.save(att);
                log.warn("Quarantined infected chat attachment {}", attachmentId);
                return;
            }
            att.setScanStatus("CLEAN");

            if (att.getMimeType() != null && att.getMimeType().toLowerCase().startsWith("image/")) {
                try {
                    BufferedImage src = ImageIO.read(new ByteArrayInputStream(rawBytes));
                    if (src != null) {
                        att.setWidth(src.getWidth());
                        att.setHeight(src.getHeight());
                        byte[] thumbBytes = resizeToJpg(src, 320);
                        String thumbKey = att.getStorageKey() + "_thumb.jpg";
                        s3MediaGateway.putObject(
                                mediaProperties.getS3().getBucket(),
                                thumbKey,
                                new ByteArrayInputStream(thumbBytes),
                                "image/jpeg",
                                thumbBytes.length
                        );
                        att.setThumbnailKey(thumbKey);
                    }
                } catch (Exception e) {
                    log.debug("Thumbnail generation skipped for attachment {}: {}", attachmentId, e.getMessage());
                }
            }
            attachmentRepository.save(att);
        });
    }

    public boolean isSafeBinaryPayload(byte[] bytes) {
        if (bytes == null || bytes.length == 0) return true;
        // Check Windows PE / Linux ELF executable magic headers
        if (bytes.length >= 2 && bytes[0] == 'M' && bytes[1] == 'Z') return false;
        if (bytes.length >= 4 && bytes[0] == 0x7F && bytes[1] == 'E' && bytes[2] == 'L' && bytes[3] == 'F') return false;
        int probeLen = Math.min(bytes.length, 4096);
        String headerText = new String(bytes, 0, probeLen, StandardCharsets.UTF_8);
        if (headerText.contains(EICAR_SIGNATURE)) return false;
        return true;
    }

    private void validateMimeType(String mimeType) {
        if (mimeType == null || mimeType.isBlank()) {
            throw new InvalidFileUploadException("mimeType is required");
        }
        String lower = mimeType.toLowerCase();
        boolean allowed = ALLOWED_MIME_PREFIXES.stream().anyMatch(lower::startsWith);
        if (!allowed) {
            throw new InvalidFileUploadException("Unsupported file type for communication attachment: " + mimeType);
        }
    }

    private byte[] resizeToJpg(BufferedImage source, int maxWidth) throws Exception {
        int targetW = Math.min(source.getWidth(), maxWidth);
        int targetH = (int) Math.max(1, ((double) source.getHeight() / source.getWidth()) * targetW);
        BufferedImage resized = new BufferedImage(targetW, targetH, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = resized.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(source, 0, 0, targetW, targetH, Color.WHITE, null);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(resized, "jpg", out);
        return out.toByteArray();
    }
}
