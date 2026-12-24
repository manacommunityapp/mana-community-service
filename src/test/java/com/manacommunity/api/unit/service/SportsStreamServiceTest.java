package com.manacommunity.api.unit.service;

import com.manacommunity.api.events.entity.EventCommunity;
import com.manacommunity.api.events.repository.EventCommunityRepository;
import com.manacommunity.api.exception.ManaCommunityException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.security.CommunityMembershipService;
import com.manacommunity.api.sports.dto.SportsStreamCameraRequest;
import com.manacommunity.api.sports.dto.SportsStreamResponse;
import com.manacommunity.api.sports.dto.StreamLiveUpdate;
import com.manacommunity.api.sports.dto.StreamTarget;
import com.manacommunity.api.sports.model.SportsMatchStream;
import com.manacommunity.api.sports.model.SportsMatchStreamCamera;
import com.manacommunity.api.sports.model.SportsMatchStreamMessage;
import com.manacommunity.api.sports.model.StreamPlatform;
import com.manacommunity.api.sports.model.StreamStatus;
import com.manacommunity.api.sports.repository.SportsMatchStreamMessageRepository;
import com.manacommunity.api.sports.repository.SportsMatchStreamRepository;
import com.manacommunity.api.sports.repository.SportsTournamentMatchRepository;
import com.manacommunity.api.sports.scheduler.SportsTournamentMatch;
import com.manacommunity.api.sports.service.impl.SportsStreamServiceImpl;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SportsStreamServiceTest {

    private static final long HOME = 7L;
    private static final long OTHER = 8L;
    private static final long ID = 42L;

    private final SportsMatchStreamRepository streams = mock(SportsMatchStreamRepository.class);
    private final SportsMatchStreamMessageRepository messages = mock(SportsMatchStreamMessageRepository.class);
    private final SportsTournamentMatchRepository matches = mock(SportsTournamentMatchRepository.class);
    private final EventCommunityRepository events = mock(EventCommunityRepository.class);
    private final CommunityMembershipService membership = mock(CommunityMembershipService.class);
    private final SimpMessagingTemplate broker = mock(SimpMessagingTemplate.class);
    private final SportsStreamServiceImpl service =
            new SportsStreamServiceImpl(streams, messages, matches, events, membership, broker);

    private final AppUser resident = user(1L, HOME, "MEMBER");
    private final AppUser outsider = user(2L, OTHER, "ADMIN");

    @BeforeEach
    void setUp() {
        SportsTournamentMatch match = new SportsTournamentMatch();
        match.setCommunity(community(HOME));
        EventCommunity event = new EventCommunity();
        event.setCommunity(community(HOME));
        when(matches.findById(ID)).thenReturn(Optional.of(match));
        when(events.findById(ID)).thenReturn(Optional.of(event));
        when(membership.isUserAuthorizedForCommunity(resident, HOME)).thenReturn(true);
        when(streams.save(any())).thenAnswer(call -> call.getArgument(0));
        when(streams.saveAndFlush(any())).thenAnswer(call -> call.getArgument(0));
        when(messages.save(any())).thenAnswer(call -> call.getArgument(0));
        when(messages.findTop100ByStreamIdOrderByIdDesc(any())).thenReturn(List.of());
    }

    @ParameterizedTest
    @EnumSource(StreamTarget.Kind.class)
    void anotherCommunityCanNeitherWatchChatNorManage(StreamTarget.Kind kind) {
        StreamTarget target = new StreamTarget(kind, ID);
        stream(target, StreamStatus.LIVE);

        assertThatThrownBy(() -> service.getStream(target, outsider)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.postMessage(target, "hi", outsider)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.postCommentary(target, "hi", outsider)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.startStream(target, null, outsider)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.endStream(target, outsider)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.removeCamera(target, 1L, outsider)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.switchActiveCamera(target, 1L, outsider)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.addCamera(target, camera("https://youtu.be/dQw4w9WgXcQ"), outsider))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(streams, never()).saveAndFlush(any());
        verify(messages, never()).save(any());
    }

    @Test
    void theFirstVideoLinkSetsUpAnEventStream() {
        SportsStreamResponse response =
                service.addCamera(StreamTarget.event(ID), camera("https://youtu.be/dQw4w9WgXcQ"), resident);

        assertThat(response.getEventId()).isEqualTo(ID);
        assertThat(response.getMatchId()).isNull();
        assertThat(response.getStatus()).isEqualTo(StreamStatus.OFFLINE);
        assertThat(response.getCameras()).singleElement().satisfies(c -> assertThat(c.isActive()).isTrue());
    }

    @Test
    void aLinkToAnyOtherSiteIsRefused() {
        assertThatThrownBy(() -> service.addCamera(StreamTarget.event(ID), camera("https://evil.example/v"), resident))
                .isInstanceOfSatisfying(ManaCommunityException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo("UNSUPPORTED_STREAM_URL"));
        verify(streams, never()).save(any());
    }

    @Test
    void aStreamWithoutVideoCannotGoLive() {
        StreamTarget target = StreamTarget.match(ID);
        stream(target, StreamStatus.OFFLINE).getCameras().clear();

        assertThatThrownBy(() -> service.startStream(target, null, resident))
                .isInstanceOfSatisfying(ManaCommunityException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo("STREAM_HAS_NO_VIDEO"));
    }

    @Test
    void anEndedStreamCanGoLiveAgain() {
        StreamTarget target = StreamTarget.match(ID);
        SportsMatchStream stream = stream(target, StreamStatus.ENDED);
        stream.setEndedAt(java.time.LocalDateTime.now());

        SportsStreamResponse response = service.startStream(target, " Final ", resident);

        assertThat(response.getStatus()).isEqualTo(StreamStatus.LIVE);
        assertThat(response.getEndedAt()).isNull();
        assertThat(response.getTitle()).isEqualTo("Final");
    }

    @Test
    void chatShowsTheNameAndNeverTheEmail() {
        StreamTarget target = StreamTarget.event(ID);
        stream(target, StreamStatus.LIVE);

        service.postMessage(target, " Go team ", resident);

        ArgumentCaptor<Object> sent = ArgumentCaptor.forClass(Object.class);
        verify(broker).convertAndSend(eq("/topic/events/42/stream"), sent.capture());
        StreamLiveUpdate update = (StreamLiveUpdate) sent.getValue();
        assertThat(update.type()).isEqualTo(StreamLiveUpdate.Type.MESSAGE);
        assertThat(update.message().getAuthorName()).isEqualTo("Name 1");
        assertThat(update.message().getText()).isEqualTo("Go team");
        assertThat(update.message().isCommentary()).isFalse();
    }

    @Test
    void anAuthorWithoutANameIsNotIdentifiedByEmail() {
        StreamTarget target = StreamTarget.event(ID);
        stream(target, StreamStatus.LIVE);
        resident.setFullName(null);

        service.postMessage(target, "hi", resident);

        ArgumentCaptor<SportsMatchStreamMessage> saved = ArgumentCaptor.forClass(SportsMatchStreamMessage.class);
        verify(messages).save(saved.capture());
        assertThat(saved.getValue().getAuthorName()).isEqualTo("Resident");
    }

    @Test
    void chatIsClosedOnceTheStreamEnds() {
        StreamTarget target = StreamTarget.match(ID);
        stream(target, StreamStatus.ENDED);

        assertThatThrownBy(() -> service.postMessage(target, "hi", resident))
                .isInstanceOfSatisfying(ManaCommunityException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo("STREAM_NOT_LIVE"));
    }

    @Test
    void switchingTheVideoLeavesOneActiveAndTellsViewers() {
        StreamTarget target = StreamTarget.match(ID);
        SportsMatchStream stream = stream(target, StreamStatus.LIVE);
        stream.getCameras().add(cam(stream, 2L, false));

        SportsStreamResponse response = service.switchActiveCamera(target, 2L, resident);

        assertThat(response.getCameras()).filteredOn(SportsStreamResponse.CameraDto::isActive)
                .extracting(SportsStreamResponse.CameraDto::getId).containsExactly(2L);
        ArgumentCaptor<Object> sent = ArgumentCaptor.forClass(Object.class);
        verify(broker).convertAndSend(eq("/topic/match/42/stream"), sent.capture());
        assertThat(((StreamLiveUpdate) sent.getValue()).stream().getMessages()).isNull();
    }

    @Test
    void anUnknownVideoIsNotFoundAndNothingChanges() {
        StreamTarget target = StreamTarget.match(ID);
        stream(target, StreamStatus.LIVE);

        assertThatThrownBy(() -> service.switchActiveCamera(target, 99L, resident))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(streams, never()).saveAndFlush(any());
    }

    private SportsMatchStream stream(StreamTarget target, StreamStatus status) {
        boolean match = target.kind() == StreamTarget.Kind.MATCH;
        SportsMatchStream stream = SportsMatchStream.builder().id(5L).status(status)
                .matchId(match ? target.id() : null).eventId(match ? null : target.id())
                .cameras(new ArrayList<>()).build();
        stream.getCameras().add(cam(stream, 1L, true));
        when(match ? streams.findByMatchId(ID) : streams.findByEventId(ID)).thenReturn(Optional.of(stream));
        return stream;
    }

    private static SportsMatchStreamCamera cam(SportsMatchStream stream, Long id, boolean active) {
        return SportsMatchStreamCamera.builder().id(id).stream(stream).label("Main").url("u").embedUrl("e")
                .platform(StreamPlatform.YOUTUBE).active(active).build();
    }

    private static SportsStreamCameraRequest camera(String url) {
        SportsStreamCameraRequest request = new SportsStreamCameraRequest();
        request.setLabel("Main");
        request.setUrl(url);
        return request;
    }

    private static Community community(long id) {
        Community community = new Community();
        community.setId(id);
        return community;
    }

    private static AppUser user(Long id, long communityId, String role) {
        return AppUser.builder().id(id).email("user" + id + "@mana.test").fullName("Name " + id)
                .role(role).community(community(communityId)).build();
    }
}
