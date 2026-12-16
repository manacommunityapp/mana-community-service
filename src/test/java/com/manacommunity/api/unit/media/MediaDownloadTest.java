package com.manacommunity.api.unit.media;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.media.config.MediaProperties;
import com.manacommunity.api.media.controller.MediaController;
import com.manacommunity.api.media.entity.MediaModule;
import com.manacommunity.api.media.entity.MediaObject;
import com.manacommunity.api.media.entity.MediaStatus;
import com.manacommunity.api.media.entity.MediaType;
import com.manacommunity.api.media.repository.MediaRepository;
import com.manacommunity.api.media.repository.MediaUploadSessionRepository;
import com.manacommunity.api.media.service.MediaKeyGenerator;
import com.manacommunity.api.media.service.MediaService;
import com.manacommunity.api.media.service.MediaUrlService;
import com.manacommunity.api.media.service.MediaValidator;
import com.manacommunity.api.media.service.MimeTypeDetector;
import com.manacommunity.api.media.service.S3MediaGateway;
import com.manacommunity.api.storage.FileStreamResource;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.http.AbortableInputStream;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MediaDownloadTest {

    @Mock private MediaRepository mediaRepo;
    @Mock private MediaUploadSessionRepository sessionRepo;
    @Mock private S3MediaGateway s3Gateway;
    @Mock private MediaKeyGenerator keyGen;
    @Mock private MimeTypeDetector mimeDetector;
    @Mock private MediaUrlService urlService;
    @Mock private MediaProperties props;
    @Mock private MediaValidator mediaValidator;
    @Mock private LoggedInUserService loggedInUserService;

    private MediaService mediaService;
    private MediaController mediaController;

    @BeforeEach
    void setUp() {
        mediaService = new MediaService(
                mediaRepo, sessionRepo, s3Gateway, keyGen, mimeDetector, urlService, props, mediaValidator);
        mediaController = new MediaController(mediaService, loggedInUserService);
    }

    @Test
    void downloadStreamsS3BytesWithPrivateCacheAndInlineDisposition() throws Exception {
        UUID externalId = UUID.fromString("550e8400-e29b-41d4-a716-446655440000");
        MediaObject obj = MediaObject.builder()
                .externalId(externalId)
                .module(MediaModule.USER)
                .moduleId("family-154")
                .communityId(10L)
                .originalFileName("meera.jpg")
                .storedFileName("abc.jpg")
                .mimeType("image/jpeg")
                .extension("jpg")
                .fileSize(9L)
                .mediaType(MediaType.IMAGE)
                .bucketName("manacommunityhub")
                .s3Key("users/10/family-154/abc.jpg")
                .status(MediaStatus.ACTIVE)
                .uploadedBy(1L)
                .build();

        byte[] imageBytes = "fake-jpeg".getBytes(StandardCharsets.UTF_8);
        GetObjectResponse s3Meta = GetObjectResponse.builder()
                .contentType("image/jpeg")
                .contentLength((long) imageBytes.length)
                .eTag("\"etag-1\"")
                .build();
        ResponseInputStream<GetObjectResponse> s3Stream = new ResponseInputStream<>(
                s3Meta, AbortableInputStream.create(new ByteArrayInputStream(imageBytes)));

        AppUser caller = new AppUser();
        caller.setId(1L);
        UserPrincipal principal = mock(UserPrincipal.class);
        when(loggedInUserService.resolveContext(principal))
                .thenReturn(new LoggedInUserService.ResolvedUser(caller, false, 10L));
        when(mediaRepo.findByExternalIdAndCommunityIdAndDeletedFalse(externalId, 10L))
                .thenReturn(Optional.of(obj));
        when(s3Gateway.getObjectStream("manacommunityhub", "users/10/family-154/abc.jpg"))
                .thenReturn(s3Stream);

        ResponseEntity<StreamingResponseBody> res = mediaController.download(externalId, principal);

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(res.getHeaders().getContentType().toString()).isEqualTo("image/jpeg");
        assertThat(res.getHeaders().getContentLength()).isEqualTo(9L);
        assertThat(res.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION))
                .isEqualTo("inline; filename=\"meera.jpg\"");
        assertThat(res.getHeaders().getCacheControl()).contains("private");

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        res.getBody().writeTo(out);
        assertThat(out.toByteArray()).isEqualTo(imageBytes);
    }

    @Test
    void downloadThrowsResourceNotFoundWhenS3ObjectMissing() {
        UUID externalId = UUID.fromString("550e8400-e29b-41d4-a716-446655440001");
        MediaObject obj = MediaObject.builder()
                .externalId(externalId)
                .module(MediaModule.USER)
                .moduleId("family-154")
                .communityId(10L)
                .originalFileName("missing.jpg")
                .storedFileName("missing.jpg")
                .mimeType("image/jpeg")
                .extension("jpg")
                .fileSize(100L)
                .mediaType(MediaType.IMAGE)
                .bucketName("manacommunityhub")
                .s3Key("users/10/family-154/missing.jpg")
                .status(MediaStatus.ACTIVE)
                .uploadedBy(1L)
                .build();

        when(mediaRepo.findByExternalIdAndCommunityIdAndDeletedFalse(externalId, 10L))
                .thenReturn(Optional.of(obj));
        when(s3Gateway.getObjectStream("manacommunityhub", "users/10/family-154/missing.jpg"))
                .thenThrow(NoSuchKeyException.builder().message("No such key").build());

        assertThatThrownBy(() -> mediaService.downloadMedia(externalId, 10L))
                .isInstanceOf(ResourceNotFoundException.class);
    }
}
