package com.manacommunity.api.visitor;

import com.manacommunity.api.model.Community;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.visitor.dto.GroupEntryView;
import com.manacommunity.api.visitor.entity.GroupGuest;
import com.manacommunity.api.visitor.entity.GroupInvite;
import com.manacommunity.api.visitor.repository.GroupInviteRepository;
import com.manacommunity.api.visitor.service.GroupInviteService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class GroupInviteServiceTest {

    GroupInviteRepository repo = mock(GroupInviteRepository.class);
    com.manacommunity.api.service.NotificationManagementService notifications =
            mock(com.manacommunity.api.service.NotificationManagementService.class);
    GroupInviteService service = new GroupInviteService(repo, notifications);
    GroupInvite invite;

    @BeforeEach
    void setUp() {
        Community community = Community.builder().id(5L).build();
        AppUser host = new AppUser();
        host.setId(1L);
        host.setFullName("Host Person");
        host.setFlatNo("C-12");
        invite = GroupInvite.builder().id(7L).host(host).community(community).title("Birthday")
                .passCode("ABCD1234").status("ACTIVE").eventDate(LocalDate.now())
                .guests(new ArrayList<>()).build();
        invite.getGuests().add(GroupGuest.builder().id(70L).groupInvite(invite).name("Asha").build());
        invite.getGuests().add(GroupGuest.builder().id(71L).groupInvite(invite).name("Ravi").build());
        when(repo.findById(7L)).thenReturn(Optional.of(invite));
        when(repo.findByPassCode("ABCD1234")).thenReturn(Optional.of(invite));
        when(repo.save(any(GroupInvite.class))).thenAnswer(i -> i.getArgument(0));
    }

    @Test
    void lookupByCodeIsCaseInsensitiveAndShowsArrivals() {
        GroupEntryView view = service.lookupForGate(" abcd1234 ", 5L);
        assertThat(view.getTotalGuests()).isEqualTo(2);
        assertThat(view.getCheckedInCount()).isZero();
        assertThat(view.getFlatNumber()).isEqualTo("C-12");
    }

    @Test
    void anotherCommunityCannotLookUpOrAdmit() {
        assertThatThrownBy(() -> service.lookupForGate("ABCD1234", 6L)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> service.checkInGuest(7L, 70L, "G", null, 6L)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> service.checkInGuest(7L, 70L, "G", null, null)).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void checkInStoresPhotoAndWhoAdmittedAndRefusesRepeat() {
        GroupEntryView view = service.checkInGuest(7L, 70L, "Guard Bahadur", "data:image/jpeg;base64,AAA", 5L);
        assertThat(view.getCheckedInCount()).isEqualTo(1);
        GroupGuest g = invite.getGuests().get(0);
        assertThat(g.getCheckedInBy()).isEqualTo("Guard Bahadur");
        assertThat(g.getCheckedInAt()).isNotNull();
        assertThat(g.hasEntryPhoto()).isTrue();
        assertThat(invite.getGuests().get(1).hasEntryPhoto()).isFalse();
        assertThatThrownBy(() -> service.checkInGuest(7L, 70L, "G", null, 5L))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("already");
    }

    @Test
    void refusesCancelledInvitesWrongDayAndForeignGuests() {
        assertThatThrownBy(() -> service.checkInGuest(7L, 999L, "G", null, 5L))
                .isInstanceOf(IllegalArgumentException.class);
        invite.setEventDate(LocalDate.now().plusDays(2));
        assertThatThrownBy(() -> service.checkInGuest(7L, 70L, "G", null, 5L))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("is for");
        invite.setEventDate(LocalDate.now());
        invite.setStatus("CANCELLED");
        assertThatThrownBy(() -> service.checkInGuest(7L, 70L, "G", null, 5L))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("CANCELLED");
    }

    @Test
    void theHostIsToldWhenAGuestArrives_andAFailedNoticeDoesNotBlockEntry() {
        service.checkInGuest(7L, 70L, "Guard", null, 5L);
        org.mockito.Mockito.verify(notifications).createNotification(
                org.mockito.ArgumentMatchers.eq(1L), any(), any(), org.mockito.ArgumentMatchers.eq("Guest arrived"),
                org.mockito.ArgumentMatchers.contains("Asha"), any(), any(), org.mockito.ArgumentMatchers.eq(7L), any(), any(),
                org.mockito.ArgumentMatchers.eq(5L));

        when(notifications.createNotification(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenThrow(new IllegalStateException("push is down"));
        assertThat(service.checkInGuest(7L, 71L, "Guard", null, 5L).getCheckedInCount()).isEqualTo(2);
    }
}
