package com.manacommunity.api.emergency.service;

import com.manacommunity.api.emergency.entity.SosIncident;
import com.manacommunity.api.emergency.repository.SosIncidentNoteRepository;
import com.manacommunity.api.emergency.repository.SosIncidentRepository;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SosCaseworkServiceTest {

    @Mock SosIncidentRepository incidents;
    @Mock SosIncidentNoteRepository notes;
    @Mock ApplicationEventPublisher events;
    @InjectMocks SosCaseworkService service;

    private static AppUser guardOf(long communityId) {
        AppUser guard = mock(AppUser.class);
        Community community = mock(Community.class);
        lenient().when(community.getId()).thenReturn(communityId);
        lenient().when(guard.getCommunity()).thenReturn(community);
        lenient().when(guard.hasRole(anyString())).thenReturn(true);
        return guard;
    }

    @Test
    @DisplayName("a guard of another society cannot read or touch an incident")
    void otherSocietyIsNotFound() {
        Community own = mock(Community.class);
        when(own.getId()).thenReturn(1L);
        SosIncident incident = mock(SosIncident.class);
        when(incident.getCommunity()).thenReturn(own);
        when(incidents.findById(9L)).thenReturn(Optional.of(incident));

        assertThatThrownBy(() -> service.notes(guardOf(2L), 9L)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.setArrivalEstimate(guardOf(2L), 9L, 5))
                .isInstanceOf(ResourceNotFoundException.class);
        verifyNoInteractions(events);
    }
}
