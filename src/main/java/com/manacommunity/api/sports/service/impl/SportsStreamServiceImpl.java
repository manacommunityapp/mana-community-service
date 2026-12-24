package com.manacommunity.api.sports.service.impl;

import com.manacommunity.api.events.entity.EventCommunity;
import com.manacommunity.api.events.repository.EventCommunityRepository;
import com.manacommunity.api.exception.ManaCommunityException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.security.CommunityMembershipService;
import com.manacommunity.api.sports.dto.LiveStreamSummary;
import com.manacommunity.api.sports.dto.SportsStreamCameraRequest;
import com.manacommunity.api.sports.dto.SportsStreamResponse;
import com.manacommunity.api.sports.dto.StreamLiveUpdate;
import com.manacommunity.api.sports.dto.StreamTarget;
import com.manacommunity.api.sports.model.SportsMatchStream;
import com.manacommunity.api.sports.model.SportsMatchStreamCamera;
import com.manacommunity.api.sports.model.SportsMatchStreamMessage;
import com.manacommunity.api.sports.model.StreamStatus;
import com.manacommunity.api.sports.repository.SportsMatchStreamMessageRepository;
import com.manacommunity.api.sports.repository.SportsMatchStreamRepository;
import com.manacommunity.api.sports.repository.SportsTournamentMatchRepository;
import com.manacommunity.api.sports.scheduler.SportsTournamentMatch;
import com.manacommunity.api.sports.service.SportsStreamService;
import com.manacommunity.api.sports.service.StreamEmbedResolver;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

@Slf4j
@Service
@RequiredArgsConstructor
public class SportsStreamServiceImpl implements SportsStreamService {

    private static final String SUPER_ADMIN = "SUPER_ADMIN";

    private final SportsMatchStreamRepository streamRepo;
    private final SportsMatchStreamMessageRepository messageRepo;
    private final SportsTournamentMatchRepository matchRepo;
    private final EventCommunityRepository eventRepo;
    private final CommunityMembershipService membershipService;
    private final SimpMessagingTemplate messagingTemplate;

    @Override
    @Transactional(readOnly = true)
    public SportsStreamResponse getStream(StreamTarget target, AppUser viewer) {
        requireViewer(target, viewer);
        return find(target).map(this::toResponseWithChat).orElseGet(() -> toResponse(newStream(target), List.of()));
    }

    @Override
    @Transactional
    public SportsStreamResponse startStream(StreamTarget target, String title, AppUser manager) {
        requireManager(target, manager);
        SportsMatchStream stream = require(target);
        if (stream.getCameras().isEmpty()) {
            throw new ManaCommunityException("Add a video link before going live", HttpStatus.CONFLICT, "STREAM_HAS_NO_VIDEO");
        }
        stream.setStatus(StreamStatus.LIVE);
        stream.setStartedAt(LocalDateTime.now());
        stream.setEndedAt(null);
        if (title != null && !title.isBlank()) stream.setTitle(title.trim());
        return saveAndPublish(target, stream);
    }

    @Override
    @Transactional
    public SportsStreamResponse endStream(StreamTarget target, AppUser manager) {
        requireManager(target, manager);
        SportsMatchStream stream = require(target);
        stream.setStatus(StreamStatus.ENDED);
        stream.setEndedAt(LocalDateTime.now());
        return saveAndPublish(target, stream);
    }

    @Override
    @Transactional
    public SportsStreamResponse addCamera(StreamTarget target, SportsStreamCameraRequest req, AppUser manager) {
        requireManager(target, manager);
        StreamEmbedResolver.Embed embed = StreamEmbedResolver.resolve(req.getUrl())
                .orElseThrow(() -> new ManaCommunityException("Use an https YouTube video or live link, or a Twitch channel link",
                        HttpStatus.BAD_REQUEST, "UNSUPPORTED_STREAM_URL"));
        SportsMatchStream stream = find(target).orElseGet(() -> streamRepo.save(newStream(target)));
        stream.getCameras().add(SportsMatchStreamCamera.builder()
                .stream(stream)
                .label(req.getLabel().trim())
                .url(req.getUrl().trim())
                .embedUrl(embed.embedUrl())
                .platform(embed.platform())
                .active(stream.getCameras().isEmpty())
                .build());
        return saveAndPublish(target, stream);
    }

    @Override
    @Transactional
    public SportsStreamResponse removeCamera(StreamTarget target, Long cameraId, AppUser manager) {
        requireManager(target, manager);
        SportsMatchStream stream = require(target);
        stream.getCameras().remove(requireCamera(stream, cameraId));
        if (!stream.getCameras().isEmpty()
                && stream.getCameras().stream().noneMatch(c -> Boolean.TRUE.equals(c.getActive()))) {
            stream.getCameras().get(0).setActive(true);
        }
        return saveAndPublish(target, stream);
    }

    @Override
    @Transactional
    public SportsStreamResponse switchActiveCamera(StreamTarget target, Long cameraId, AppUser manager) {
        requireManager(target, manager);
        SportsMatchStream stream = require(target);
        requireCamera(stream, cameraId);
        stream.getCameras().forEach(c -> c.setActive(c.getId().equals(cameraId)));
        return saveAndPublish(target, stream);
    }

    @Override
    @Transactional
    public SportsStreamResponse postMessage(StreamTarget target, String text, AppUser author) {
        requireViewer(target, author);
        SportsMatchStream stream = require(target);
        if (stream.getStatus() != StreamStatus.LIVE) {
            throw new ManaCommunityException("Chat is open only while the stream is live", HttpStatus.CONFLICT, "STREAM_NOT_LIVE");
        }
        return post(target, stream, text, author, false);
    }

    @Override
    @Transactional
    public SportsStreamResponse postCommentary(StreamTarget target, String text, AppUser manager) {
        requireManager(target, manager);
        return post(target, require(target), text, manager, true);
    }

    @Override
    @Transactional(readOnly = true)
    public List<LiveStreamSummary> liveStreams(StreamTarget.Kind kind, AppUser viewer) {
        Long communityId = communityOf(viewer);
        if (communityId == null) return List.of();
        return kind == StreamTarget.Kind.MATCH
                ? streamRepo.findLiveMatchStreams(communityId)
                : streamRepo.findLiveEventStreams(communityId);
    }

    private SportsStreamResponse post(StreamTarget target, SportsMatchStream stream, String text, AppUser author,
                                      boolean commentary) {
        String name = author.getFullName();
        SportsMatchStreamMessage saved = messageRepo.save(SportsMatchStreamMessage.builder()
                .stream(stream)
                .authorName(name == null || name.isBlank() ? "Resident" : name.length() > 100 ? name.substring(0, 100) : name)
                .text(text.trim())
                .commentary(commentary)
                .build());
        publish(target, new StreamLiveUpdate(StreamLiveUpdate.Type.MESSAGE, null, toMessage(saved)));
        return toResponseWithChat(stream);
    }

    // ── Access ────────────────────────────────────────────────────

    /** Someone else's community gets the same answer as an id that does not exist. */
    private void requireViewer(StreamTarget target, AppUser user) {
        if (!membershipService.isUserAuthorizedForCommunity(user, ownerCommunityId(target))) {
            throw notFound(target);
        }
    }

    /** Permissions are granted for the active community, so managing needs that community to own the stream. */
    private void requireManager(StreamTarget target, AppUser user) {
        Long owner = ownerCommunityId(target);
        if (!user.hasRole(SUPER_ADMIN) && !owner.equals(communityOf(user))) {
            throw notFound(target);
        }
    }

    private Long ownerCommunityId(StreamTarget target) {
        return (target.kind() == StreamTarget.Kind.MATCH
                ? matchRepo.findById(target.id()).map(SportsTournamentMatch::getCommunity)
                : eventRepo.findById(target.id()).map(EventCommunity::getCommunity))
                .orElseThrow(() -> notFound(target))
                .getId();
    }

    private static Long communityOf(AppUser user) {
        return user.getCommunity() != null ? user.getCommunity().getId() : null;
    }

    private static ResourceNotFoundException notFound(StreamTarget target) {
        return new ResourceNotFoundException(target.kind() == StreamTarget.Kind.MATCH ? "Match" : "Event", target.id());
    }

    // ── Loading and saving ────────────────────────────────────────

    private Optional<SportsMatchStream> find(StreamTarget target) {
        return target.kind() == StreamTarget.Kind.MATCH
                ? streamRepo.findByMatchId(target.id())
                : streamRepo.findByEventId(target.id());
    }

    private SportsMatchStream require(StreamTarget target) {
        return find(target).orElseThrow(() -> new ManaCommunityException(
                "No stream has been set up yet. Add a video link first", HttpStatus.CONFLICT, "STREAM_NOT_SET_UP"));
    }

    private static SportsMatchStreamCamera requireCamera(SportsMatchStream stream, Long cameraId) {
        return stream.getCameras().stream().filter(c -> c.getId().equals(cameraId)).findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Camera", cameraId));
    }

    private static SportsMatchStream newStream(StreamTarget target) {
        return target.kind() == StreamTarget.Kind.MATCH
                ? SportsMatchStream.builder().matchId(target.id()).build()
                : SportsMatchStream.builder().eventId(target.id()).build();
    }

    private SportsStreamResponse saveAndPublish(StreamTarget target, SportsMatchStream stream) {
        SportsMatchStream saved = streamRepo.saveAndFlush(stream);
        publish(target, new StreamLiveUpdate(StreamLiveUpdate.Type.STATE, toResponse(saved, null), null));
        return toResponseWithChat(saved);
    }

    private void publish(StreamTarget target, StreamLiveUpdate update) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            send(target, update);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                send(target, update);
            }
        });
    }

    private void send(StreamTarget target, StreamLiveUpdate update) {
        try {
            messagingTemplate.convertAndSend(target.topic(), update);
        } catch (MessagingException e) {
            log.warn("Live update not delivered to {}: {}", target.topic(), e.getMessage());
        }
    }

    // ── Mapping ───────────────────────────────────────────────────

    private SportsStreamResponse toResponseWithChat(SportsMatchStream stream) {
        return toResponse(stream, messageRepo.findTop100ByStreamIdOrderByIdDesc(stream.getId()).stream()
                .sorted(Comparator.comparing(SportsMatchStreamMessage::getId))
                .map(SportsStreamServiceImpl::toMessage)
                .toList());
    }

    private static SportsStreamResponse toResponse(SportsMatchStream s, List<SportsStreamResponse.MessageDto> messages) {
        return SportsStreamResponse.builder()
                .matchId(s.getMatchId())
                .eventId(s.getEventId())
                .status(s.getStatus())
                .title(s.getTitle())
                .startedAt(s.getStartedAt())
                .endedAt(s.getEndedAt())
                .cameras(s.getCameras().stream().map(c -> SportsStreamResponse.CameraDto.builder()
                        .id(c.getId())
                        .label(c.getLabel())
                        .url(c.getUrl())
                        .embedUrl(c.getEmbedUrl())
                        .platform(c.getPlatform().name())
                        .active(Boolean.TRUE.equals(c.getActive()))
                        .build()).toList())
                .messages(messages)
                .build();
    }

    private static SportsStreamResponse.MessageDto toMessage(SportsMatchStreamMessage m) {
        return SportsStreamResponse.MessageDto.builder()
                .id(m.getId())
                .authorName(m.getAuthorName())
                .text(m.getText())
                .commentary(Boolean.TRUE.equals(m.getCommentary()))
                .postedAt(m.getPostedAt())
                .build();
    }
}
