package com.manacommunity.api.unit.service;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.finance.split.*;
import com.manacommunity.api.finance.split.SplitBillService.*;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@DisplayName("Split bills between neighbours")
class SplitBillServiceTest {

    private final SplitBillRepository repo = mock(SplitBillRepository.class);
    private final AppUserRepository users = mock(AppUserRepository.class);
    private final SplitBillService service = new SplitBillService(repo, users);

    private static AppUser user(long id, long community) {
        return AppUser.builder().id(id).fullName("User " + id).community(Community.builder().id(community).build()).build();
    }

    @org.junit.jupiter.api.BeforeEach
    void stubSave() {
        doAnswer(i -> {
            SplitBill s = i.getArgument(0);
            if (s.getId() == null) s.setId(1L);
            long n = 10;
            for (SplitBillMember m : s.getMembers()) if (m.getId() == null) m.setId(n++);
            return s;
        }).when(repo).save(any());
    }

    private SplitView create(AppUser creator, String vpa, Long otherUserId) {
        return service.create(creator, new CreateRequest("Diesel", null, 100.0, "EQUAL", List.of(
                new MemberInput(String.valueOf(creator.getId()), "Me", "A-1", 33.34),
                new MemberInput(otherUserId == null ? "member-1" : String.valueOf(otherUserId), "Ananya", null, 33.33),
                new MemberInput("member-2", "Vikram", null, 33.33)), "utility", vpa));
    }

    @Test
    @DisplayName("The creator's own share counts as paid; only a resident of the same society gets linked")
    void create() {
        AppUser me = user(1, 5);
        when(users.findById(2L)).thenReturn(Optional.of(user(2, 5)));
        SplitView v = create(me, "me@okbank", 2L);
        assertThat(v.settled_amount()).isEqualTo(33.34);
        assertThat(v.pending_amount()).isEqualTo(66.66);
        assertThat(v.status()).isEqualTo("PARTIALLY_SETTLED");
        assertThat(v.is_creator()).isTrue();

        when(users.findById(3L)).thenReturn(Optional.of(user(3, 9)));
        SplitView other = create(me, null, 3L);
        assertThat(other.members().get(1).is_you()).isFalse();
    }

    @Test
    @DisplayName("Shares must add up to the total, and a bad UPI ID is refused")
    void validation() {
        AppUser me = user(1, 5);
        assertThatThrownBy(() -> service.create(me, new CreateRequest("X", null, 100.0, "EQUAL", List.of(
                new MemberInput("1", "Me", null, 10.0), new MemberInput(null, "B", null, 10.0)), "OTHER", null)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> create(me, "not a upi", null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Payment links need the creator's UPI ID; only the creator marks a share received; outsiders see nothing")
    void settle() {
        AppUser me = user(1, 5);
        create(me, "me@okbank", null);
        org.mockito.ArgumentCaptor<SplitBill> saved = org.mockito.ArgumentCaptor.forClass(SplitBill.class);
        verify(repo, atLeastOnce()).save(saved.capture());
        SplitBill split = saved.getValue();
        when(repo.findById(1L)).thenReturn(Optional.of(split));

        SettleResult link = service.paymentLink(1L, me, new SettleRequest("11", null));
        assertThat(link.upi_intent_url()).startsWith("upi://pay?pa=me%40okbank").contains("am=33.33");

        assertThatThrownBy(() -> service.paymentLink(1L, user(7, 5), new SettleRequest("11", null))).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.paymentLink(1L, me, new SettleRequest("10", null))).isInstanceOf(IllegalStateException.class);

        SplitView after = service.markReceived(1L, "11", me);
        assertThat(after.settled_amount()).isEqualTo(66.67);

        split.getMembers().get(2).setMemberUserId(8L);
        assertThatThrownBy(() -> service.markReceived(1L, "12", user(8, 5))).isInstanceOf(AccessDeniedException.class);

        split.setPayeeVpa(null);
        assertThatThrownBy(() -> service.paymentLink(1L, user(8, 5), new SettleRequest("12", null))).isInstanceOf(IllegalStateException.class);
    }

}
