package com.manacommunity.api.childsecurity.service;

import com.manacommunity.api.childsecurity.entity.ChildProfile;
import com.manacommunity.api.childsecurity.entity.GuardianAuthorization;
import com.manacommunity.api.childsecurity.repository.ChildExitRequestRepository;
import com.manacommunity.api.childsecurity.repository.ChildProfileRepository;
import com.manacommunity.api.childsecurity.repository.GuardianAuthorizationRepository;
import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.safety.alert.SafetyAlertDispatcher;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ChildGuardianServiceTest {

    @Mock ChildProfileRepository children;
    @Mock GuardianAuthorizationRepository guardians;
    @Mock ChildExitRequestRepository exits;
    @Mock SafetyAlertDispatcher dispatcher;
    @InjectMocks ChildGuardianService service;

    private static AppUser member(long id, String phone) {
        AppUser user = mock(AppUser.class);
        lenient().when(user.getId()).thenReturn(id);
        lenient().when(user.getPhone()).thenReturn(phone);
        lenient().when(user.getFullName()).thenReturn("Asha");
        lenient().when(user.getFlatNo()).thenReturn("502");
        return user;
    }

    @Test
    @DisplayName("an entry linked to an account cannot be answered by another account with the same number")
    void linkedEntryBelongsToItsAccount() {
        GuardianAuthorization linked = GuardianAuthorization.builder().userId(7L).guardianPhone("9000000001").build();
        GuardianAuthorization unlinked = GuardianAuthorization.builder().guardianPhone("+91 90000 00001").build();

        assertThat(GuardianIdentity.matches(linked, member(7L, "9111111111"))).isTrue();
        assertThat(GuardianIdentity.matches(linked, member(8L, "9000000001"))).isFalse();
        assertThat(GuardianIdentity.matches(unlinked, member(8L, "9000000001"))).isTrue();
    }

    @Test
    @DisplayName("a parent's registration waits for verification")
    void registrationStartsUnverified() {
        when(children.save(any())).thenAnswer(i -> i.getArgument(0));
        when(guardians.save(any())).thenAnswer(i -> i.getArgument(0));

        service.register("1", member(7L, "9000000001"), new ChildGuardianService.NewChild("Anu", 6, null, true));

        ArgumentCaptor<ChildProfile> saved = ArgumentCaptor.forClass(ChildProfile.class);
        verify(children).save(saved.capture());
        assertThat(saved.getValue().getStatus()).isEqualTo(ChildProfile.ChildStatus.INACTIVE);
        assertThat(saved.getValue().getFlatNumber()).isEqualTo("502");
    }

    @Test
    @DisplayName("someone who is not the primary parent cannot add guardians")
    void strangerCannotAddGuardians() {
        when(guardians.findByCommunityIdAndIsActiveTrue("1")).thenReturn(List.of());

        assertThatThrownBy(() -> service.addGuardian("1", member(9L, "9222222222"), 3L,
                new ChildGuardianService.NewGuardian("X", "9222222222", "Uncle", "PARENT")))
                .isInstanceOf(UnauthorizedActionException.class);
    }
}
