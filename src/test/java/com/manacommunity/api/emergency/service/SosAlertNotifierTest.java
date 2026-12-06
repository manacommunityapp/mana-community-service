package com.manacommunity.api.emergency.service;

import com.manacommunity.api.healthguard.entity.EmergencyContact;
import com.manacommunity.api.healthguard.repository.EmergencyContactRepository;
import com.manacommunity.api.resident.repository.FlatMembershipRepository;
import com.manacommunity.api.safety.alert.SafetyAlertDispatcher;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SosAlertNotifierTest {

    @Mock AppUserRepository userRepository;
    @Mock FlatMembershipRepository membershipRepository;
    @Mock EmergencyContactRepository contactRepository;
    @Mock SafetyAlertDispatcher dispatcher;

    @InjectMocks SosAlertNotifier notifier;

    private static AppUser user(long id) {
        AppUser user = mock(AppUser.class);
        when(user.getId()).thenReturn(id);
        return user;
    }

    private static SosAlertRequested sos() {
        return new SosAlertRequested(1L, 5L, 42L, "Asha", "Tower A, Flat 204", "GENERAL_PANIC", false);
    }

    @Test
    @DisplayName("guards are alerted once each, even with two responder roles, and never the caller")
    void alertsRespondersOnce() {
        AppUser guard = user(7L);
        AppUser caller = user(42L);
        when(userRepository.findByCommunityIdAndUserRoleName(eq(5L), anyString())).thenReturn(List.of());
        when(userRepository.findByCommunityIdAndUserRoleName(5L, "GUARD")).thenReturn(List.of(guard, caller));
        when(userRepository.findByCommunityIdAndUserRoleName(5L, "SECURITY")).thenReturn(List.of(guard));
        when(membershipRepository.findByUserIdWithFlatAndCommunity(42L)).thenReturn(List.of());
        when(contactRepository.findByUserIdAndNotifyOnSosTrueAndIsActiveTrueOrderByPriorityAsc(42L))
                .thenReturn(List.of());

        notifier.onSos(sos());

        verify(dispatcher, times(1)).alertUser(eq(7L), any(), contains("SOS"), contains("Asha"), any(), any());
        verify(dispatcher, never()).alertUser(eq(42L), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("an emergency contact without an account is texted")
    void textsOutsideEmergencyContact() {
        EmergencyContact contact = mock(EmergencyContact.class);
        when(contact.getPhone()).thenReturn("9000000009");
        when(userRepository.findByCommunityIdAndUserRoleName(eq(5L), anyString())).thenReturn(List.of());
        when(membershipRepository.findByUserIdWithFlatAndCommunity(42L)).thenReturn(List.of());
        when(contactRepository.findByUserIdAndNotifyOnSosTrueAndIsActiveTrueOrderByPriorityAsc(42L))
                .thenReturn(List.of(contact));
        when(dispatcher.findUserByPhone("9000000009")).thenReturn(Optional.empty());

        notifier.onSos(sos());

        verify(dispatcher).alertPhone(eq("9000000009"), contains("Asha needs help"));
    }
}
