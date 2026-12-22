package com.manacommunity.api.devices;

import com.manacommunity.api.devices.CommunityDeviceDtos.*;
import com.manacommunity.api.events.dto.EventResponse;
import com.manacommunity.api.events.service.EventService;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.noticeboard.entity.Notice;
import com.manacommunity.api.noticeboard.repository.NoticeRepository;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.*;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CommunityDeviceServiceTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 22, 10, 0);

    @Mock private CommunityDeviceRepository repository;
    @Mock private NoticeRepository noticeRepository;
    @Mock private EventService eventService;

    private CommunityDeviceService service;
    private final Community community = Community.builder().id(42L).name("Green Meadows").build();

    @BeforeEach
    void setUp() {
        service = new CommunityDeviceService(repository, noticeRepository, eventService);
        service.setClock(Clock.fixed(NOW.atZone(ZoneId.systemDefault()).toInstant(), ZoneId.systemDefault()));
        lenient().when(repository.save(any(CommunityDevice.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    private AppUser admin() {
        return AppUser.builder().id(7L).community(community).build();
    }

    private CommunityDevice device(String kind, String status, String secret) {
        return CommunityDevice.builder().id(5L).community(community).deviceId("tablet-0001").kind(kind)
                .label("Tower A lobby").status(status).secretHash(CommunityDeviceService.hash(secret))
                .lastSeenAt(NOW).build();
    }

    @Test
    void registeringCreatesAPendingDeviceAndReturnsTheSecretOnce() {
        when(repository.findByCommunityIdAndDeviceId(42L, "tablet-0001")).thenReturn(Optional.empty());

        RegisterDeviceResponse res = service.register(admin(),
                new RegisterDeviceRequest("tablet-0001", "lobby_display", "  Tower A   lobby "));

        assertThat(res.device().status()).isEqualTo(CommunityDevice.PENDING);
        assertThat(res.device().kind()).isEqualTo(CommunityDevice.LOBBY_DISPLAY);
        assertThat(res.device().label()).isEqualTo("Tower A lobby");
        assertThat(res.deviceSecret()).hasSizeGreaterThan(30);
        verify(repository).save(argThat(d -> d.getSecretHash().equals(CommunityDeviceService.hash(res.deviceSecret()))
                && !d.getSecretHash().equals(res.deviceSecret())));
    }

    @Test
    void reRegisteringAnApprovedDeviceNeedsApprovalAgain() {
        CommunityDevice existing = device(CommunityDevice.LOBBY_DISPLAY, CommunityDevice.ACTIVE, "old");
        when(repository.findByCommunityIdAndDeviceId(42L, "tablet-0001")).thenReturn(Optional.of(existing));

        RegisterDeviceResponse res = service.register(admin(), new RegisterDeviceRequest("tablet-0001", "LOBBY_DISPLAY", null));

        assertThat(res.device().status()).isEqualTo(CommunityDevice.PENDING);
        assertThat(existing.getSecretHash()).isNotEqualTo(CommunityDeviceService.hash("old"));
    }

    @Test
    void aBlockedDeviceCannotRegisterItsWayBack() {
        when(repository.findByCommunityIdAndDeviceId(42L, "tablet-0001"))
                .thenReturn(Optional.of(device(CommunityDevice.CLUBHOUSE_COUNTER, CommunityDevice.BLOCKED, "s")));

        assertThatThrownBy(() -> service.register(admin(), new RegisterDeviceRequest("tablet-0001", "CLUBHOUSE_COUNTER", null)))
                .isInstanceOf(UnauthorizedActionException.class);
    }

    @Test
    void rejectsUnknownKindsAndMalformedIds() {
        assertThatThrownBy(() -> service.register(admin(), new RegisterDeviceRequest("tablet-0001", "GATE", null)))
                .isInstanceOf(InvalidInputException.class);
        assertThatThrownBy(() -> service.register(admin(), new RegisterDeviceRequest("bad id!", "LOBBY_DISPLAY", null)))
                .isInstanceOf(InvalidInputException.class);
    }

    @Test
    void aWrongSecretIsRefused() {
        when(repository.findByDeviceId("tablet-0001"))
                .thenReturn(List.of(device(CommunityDevice.LOBBY_DISPLAY, CommunityDevice.ACTIVE, "right")));

        assertThatThrownBy(() -> service.status("tablet-0001", "wrong")).isInstanceOf(UnauthorizedActionException.class);
        assertThatThrownBy(() -> service.displayFeed("tablet-0001", null)).isInstanceOf(UnauthorizedActionException.class);
        assertThat(service.status("tablet-0001", "right").status()).isEqualTo(CommunityDevice.ACTIVE);
    }

    @Test
    void aPendingDisplayGetsItsStatusButNoContent() {
        when(repository.findByDeviceId("tablet-0001"))
                .thenReturn(List.of(device(CommunityDevice.LOBBY_DISPLAY, CommunityDevice.PENDING, "s")));

        DisplayFeedDto feed = service.displayFeed("tablet-0001", "s");

        assertThat(feed.status()).isEqualTo(CommunityDevice.PENDING);
        assertThat(feed.notices()).isEmpty();
        assertThat(feed.events()).isEmpty();
        verifyNoInteractions(noticeRepository, eventService);
    }

    @Test
    void aCounterCannotReadTheLobbyFeed() {
        when(repository.findByDeviceId("tablet-0001"))
                .thenReturn(List.of(device(CommunityDevice.CLUBHOUSE_COUNTER, CommunityDevice.ACTIVE, "s")));

        assertThat(service.displayFeed("tablet-0001", "s").notices()).isEmpty();
        verifyNoInteractions(noticeRepository, eventService);
    }

    @Test
    void anApprovedDisplayShowsOnlySocietyWideNotices() {
        when(repository.findByDeviceId("tablet-0001"))
                .thenReturn(List.of(device(CommunityDevice.LOBBY_DISPLAY, CommunityDevice.ACTIVE, "s")));
        Notice everyone = notice(1L, "Water cut on Sunday", Notice.TargetAudience.ALL, Notice.NoticeStatus.PUBLISHED, null);
        Notice owners = notice(2L, "Owners' AGM", Notice.TargetAudience.OWNERS_ONLY, Notice.NoticeStatus.PUBLISHED, null);
        Notice draft = notice(3L, "Draft", Notice.TargetAudience.ALL, Notice.NoticeStatus.DRAFT, null);
        Notice later = notice(4L, "Tomorrow", Notice.TargetAudience.ALL, Notice.NoticeStatus.PUBLISHED, NOW.plusDays(1));
        Notice tower = notice(5L, "Tower B lift", Notice.TargetAudience.BLOCK_SPECIFIC, Notice.NoticeStatus.PUBLISHED, null);
        when(noticeRepository.findActiveByCommunity(42L, NOW.toLocalDate())).thenReturn(List.of(everyone, owners, draft, later, tower));
        EventResponse diwali = EventResponse.builder().id(9L).title("Diwali mela").startDate("2026-12-28")
                .startTime("18:00").location("Clubhouse lawn").build();
        when(eventService.getUpcomingEvents(42L, null, null)).thenReturn(List.of(diwali));

        DisplayFeedDto feed = service.displayFeed("tablet-0001", "s");

        assertThat(feed.communityName()).isEqualTo("Green Meadows");
        assertThat(feed.notices()).extracting(DisplayNotice::id).containsExactly(1L);
        assertThat(feed.events()).singleElement().satisfies(e -> {
            assertThat(e.title()).isEqualTo("Diwali mela");
            assertThat(e.venue()).isEqualTo("Clubhouse lawn");
        });
    }

    @Test
    void approvingAndBlockingStayInsideTheAdminsSociety() {
        CommunityDevice pending = device(CommunityDevice.CLUBHOUSE_COUNTER, CommunityDevice.PENDING, "s");
        when(repository.findByIdAndCommunityId(5L, 42L)).thenReturn(Optional.of(pending));
        when(repository.findByIdAndCommunityId(5L, 99L)).thenReturn(Optional.empty());

        assertThat(service.approve(42L, 5L, 7L).status()).isEqualTo(CommunityDevice.ACTIVE);
        assertThat(service.setBlocked(42L, 5L, true, 7L).status()).isEqualTo(CommunityDevice.BLOCKED);
        assertThatThrownBy(() -> service.approve(42L, 5L, 7L)).isInstanceOf(InvalidInputException.class);
        assertThat(service.setBlocked(42L, 5L, false, 7L).status()).isEqualTo(CommunityDevice.ACTIVE);
        assertThatThrownBy(() -> service.approve(99L, 5L, 7L))
                .isInstanceOf(com.manacommunity.api.exception.ResourceNotFoundException.class);
    }

    private static Notice notice(Long id, String title, Notice.TargetAudience audience, Notice.NoticeStatus status,
                                 LocalDateTime scheduled) {
        Notice n = new Notice();
        n.setId(id);
        n.setTitle(title);
        n.setBody("Details for " + title);
        n.setTargetAudience(audience);
        n.setStatus(status);
        n.setScheduledPublishAt(scheduled);
        n.setCategory(Notice.NoticeCategory.GENERAL);
        n.setPriority(Notice.NoticePriority.NORMAL);
        n.setCreatedAt(NOW.minusDays(1));
        return n;
    }
}
