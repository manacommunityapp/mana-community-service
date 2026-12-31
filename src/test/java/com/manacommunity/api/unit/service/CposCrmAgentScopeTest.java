package com.manacommunity.api.unit.service;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.model.CposCrmLead;
import com.manacommunity.api.notification.provider.SmsProvider;
import com.manacommunity.api.repository.CposBrokerCommissionRepository;
import com.manacommunity.api.repository.CposCrmLeadRepository;
import com.manacommunity.api.service.impl.CposCrmServiceImpl;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("Property CRM: agents work only on their own leads; society-wide settings are admin-only")
class CposCrmAgentScopeTest {

    @Mock CposCrmLeadRepository leadRepo;
    @Mock CposBrokerCommissionRepository commissionRepo;
    @Mock SmsProvider smsProvider;
    @Mock com.manacommunity.api.repository.CposCrmActivityRepository activityRepo;
    @Mock com.manacommunity.api.user.repository.AppUserRepository appUserRepo;
    @Mock com.manacommunity.api.service.ExpoPushService expoPushService;
    @InjectMocks CposCrmServiceImpl service;

    private final Community society = Community.builder().id(1L).build();
    private CposCrmLead lead;

    @BeforeEach
    void setUp() {
        lead = CposCrmLead.builder().id(7L).community(society).leadName("Buyer")
                .phone("9000000000").stage("NEW").assignedTo("Asha Agent").build();
        when(leadRepo.findByIdAndCommunity(7L, 1L)).thenReturn(Optional.of(lead));
        when(leadRepo.save(any())).thenAnswer(i -> i.getArgument(0));
    }

    private AppUser user(String name, String... roles) {
        AppUser u = mock(AppUser.class);
        when(u.getCommunity()).thenReturn(society);
        when(u.getFullName()).thenReturn(name);
        when(u.hasRole(anyString())).thenAnswer(i -> List.of(roles).contains(i.<String>getArgument(0)));
        return u;
    }

    @Test
    @DisplayName("A lead can be marked lost from any stage without approval, with the reason kept, and reopened")
    void markLost() {
        AppUser agent = user("Asha Agent", "STAFF");
        var dto = service.updateStage(agent, 7L, "lost", "Bought elsewhere");
        org.assertj.core.api.Assertions.assertThat(lead.getStage()).isEqualTo("LOST");
        verify(activityRepo).save(argThat(a -> "LOST".equals(a.getActivityType()) && "Bought elsewhere".equals(a.getNote())));
        service.updateStage(agent, 7L, "CONTACTED");
        org.assertj.core.api.Assertions.assertThat(lead.getStage()).isEqualTo("CONTACTED");
    }

    @Test
    @DisplayName("The assigned agent works on the lead")
    void assignedAgentAllowed() {
        service.deleteLead(user("Asha Agent", "STAFF"), 7L);
        verify(leadRepo).save(any());
    }

    @Test
    @DisplayName("Anyone else in the society cannot open, change, delete or message the lead")
    void otherUsersSeeNothing() {
        AppUser resident = user("Ravi Resident", "RESIDENT");
        assertThatThrownBy(() -> service.getLeadById(resident, 7L)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.updateStage(resident, 7L, "CONTACTED")).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.deleteLead(resident, 7L)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.getDocuments(resident, 7L)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.addActivity(resident, 7L, "NOTE", "hi")).isInstanceOf(ResourceNotFoundException.class);
        verify(leadRepo, never()).save(any());
        verifyNoInteractions(smsProvider);
    }

    @Test
    @DisplayName("A CRM admin works on any lead in the society")
    void adminAllowed() {
        service.deleteLead(user("Meera Manager", "MANAGER"), 7L);
        service.deleteLead(user("Kiran Committee", "COMMUNITY_ADMIN"), 7L);
        verify(leadRepo, times(2)).save(any());
    }

    @Test
    @DisplayName("A community admin works only on their own society's leads")
    void communityAdminStaysInTheirSociety() {
        AppUser admin = user("Kiran Committee", "COMMUNITY_ADMIN");
        when(admin.getCommunity()).thenReturn(Community.builder().id(2L).build());
        assertThatThrownBy(() -> service.getLeadById(admin, 7L)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName("Lead import, the inbound API key and broker commissions are admin-only")
    void societySettingsAdminOnly() {
        AppUser agent = user("Asha Agent", "STAFF");
        assertForbidden(() -> service.importLeadsCsv(agent, "name,phone\nX,9"));
        assertForbidden(() -> service.getOrCreateInboundConfig(agent));
        assertForbidden(() -> service.updateInboundConfig(agent, List.of("Asha Agent")));
        assertForbidden(() -> service.getCommissions(agent));
        assertForbidden(() -> service.getLeadsAwaitingApproval(agent));
        verifyNoInteractions(commissionRepo);
    }

    private static void assertForbidden(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOfSatisfying(ResponseStatusException.class,
                e -> org.assertj.core.api.Assertions.assertThat(e.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
    }
}
