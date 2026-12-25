package com.manacommunity.api.healthguard.service;

import com.manacommunity.api.healthguard.dto.TriggerSosRequest;
import com.manacommunity.api.healthguard.entity.EmergencyIncident;
import com.manacommunity.api.healthguard.enums.HealthGuardEnums.ResponderAvailability;
import com.manacommunity.api.healthguard.repository.*;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.service.ExpoPushService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** An SOS must only reach responders in the caller's own society. */
@ExtendWith(MockitoExtension.class)
class HealthGuardSosScopeTest {

    @Mock private HealthProfileRepository profileRepository;
    @Mock private EmergencyContactRepository contactRepository;
    @Mock private EmergencyIncidentRepository incidentRepository;
    @Mock private EmergencyNotificationRepository notificationRepository;
    @Mock private CommunityResponderRepository responderRepository;
    @Mock private AmbulanceBookingRepository ambulanceRepository;
    @Mock private WearableDeviceRepository wearableDeviceRepository;
    @Mock private WearableHealthEventRepository wearableEventRepository;
    @Mock private AppUserRepository appUserRepository;
    @Mock private ExpoPushService expoPushService;

    private HealthGuardService service;

    @BeforeEach
    void setUp() {
        service = new HealthGuardService(profileRepository, contactRepository, incidentRepository,
                notificationRepository, responderRepository, ambulanceRepository, wearableDeviceRepository,
                wearableEventRepository, appUserRepository, expoPushService,
                mock(com.manacommunity.api.emergency.service.MedicalRequestAlert.class));
    }

    private void incidentsSaveWithId() {
        when(incidentRepository.save(any(EmergencyIncident.class))).thenAnswer(inv -> {
            EmergencyIncident incident = inv.getArgument(0);
            incident.setId(99L);
            return incident;
        });
    }

    private static AppUser user(long id, Long communityId) {
        AppUser user = AppUser.builder().id(id).fullName("Asha").build();
        if (communityId != null) user.setCommunity(Community.builder().id(communityId).build());
        return user;
    }

    @Test
    void sosAlertsOnlyRespondersInTheCallersSociety() {
        incidentsSaveWithId();
        when(appUserRepository.findById(7L)).thenReturn(Optional.of(user(7L, 42L)));
        when(responderRepository.findActiveResponderUserIdsInCommunity(42L, ResponderAvailability.AVAILABLE))
                .thenReturn(List.of(7L, 11L));

        service.triggerSos(7L, TriggerSosRequest.builder().description("Fell on stairs").build());

        verify(responderRepository).findActiveResponderUserIdsInCommunity(42L, ResponderAvailability.AVAILABLE);
        // The caller is excluded even if they are a responder themselves.
        verify(expoPushService).sendToUsers(eq(List.of(11L)), contains("Asha"), eq("Fell on stairs"), anyMap(), eq("emergency"));
    }

    @Test
    void sosFromSomeoneWithNoSocietyAlertsNoResponders() {
        incidentsSaveWithId();
        when(appUserRepository.findById(8L)).thenReturn(Optional.of(user(8L, null)));

        service.triggerSos(8L, TriggerSosRequest.builder().build());

        verify(responderRepository, never()).findActiveResponderUserIdsInCommunity(any(), any());
        verify(expoPushService, never()).sendToUsers(anyList(), anyString(), anyString(), anyMap(), anyString());
    }

    @Test
    void responderCountIsForTheCallersSocietyOnly() {
        when(appUserRepository.findById(7L)).thenReturn(Optional.of(user(7L, 42L)));
        when(responderRepository.countActiveRespondersInCommunity(42L, ResponderAvailability.AVAILABLE)).thenReturn(3L);
        when(appUserRepository.findById(8L)).thenReturn(Optional.of(user(8L, null)));

        assertThat(service.countAvailableResponders(7L)).isEqualTo(3L);
        assertThat(service.countAvailableResponders(8L)).isZero();
    }
}
