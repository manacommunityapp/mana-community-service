package com.manacommunity.api.childsecurity.service;

import com.manacommunity.api.childsecurity.entity.ChildExitRequest;
import com.manacommunity.api.childsecurity.entity.EscalationLog;
import com.manacommunity.api.childsecurity.entity.EscalationLog.EscalationMethod;
import com.manacommunity.api.childsecurity.entity.EscalationLog.EscalationOutcome;
import com.manacommunity.api.childsecurity.repository.ChildExitRequestRepository;
import com.manacommunity.api.childsecurity.repository.EscalationLogRepository;
import com.manacommunity.api.safety.alert.SafetyAlertDispatcher;
import com.manacommunity.api.telephony.exotel.service.ExotelClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ChildExitAlertDeliveryTest {

    @Mock EscalationLogRepository escalationRepo;
    @Mock ChildExitRequestRepository exitRepo;
    @Mock SafetyAlertDispatcher dispatcher;
    @Mock ExotelClient exotelClient;
    @Mock ExitEscalationStateMachine stateMachine;

    @InjectMocks GuardianAlertSender sender;

    private ChildExitRequest request;

    @BeforeEach
    void setUp() {
        request = ChildExitRequest.builder()
                .id(10L).childId(1L).childName("Arjun").flatNumber("A-204").gateId("G1")
                .requestedAt(LocalDateTime.now().minusMinutes(5))
                .escalationTimeoutSeconds(60)
                .build();
    }

    private EscalationLog attempt(EscalationMethod method) {
        EscalationLog entry = EscalationLog.builder()
                .id(7L).exitRequestId(10L).guardianId(100L).guardianPhone("9000000001")
                .method(method).outcome(EscalationOutcome.PENDING)
                .initiatedAt(LocalDateTime.now().minusMinutes(2))
                .build();
        when(escalationRepo.findById(7L)).thenReturn(Optional.of(entry));
        when(exitRepo.findById(10L)).thenReturn(Optional.of(request));
        return entry;
    }

    @Test
    @DisplayName("a guardian without an account is still texted")
    void textsGuardianWithoutAccount() {
        EscalationLog entry = attempt(EscalationMethod.PUSH_NOTIFICATION);
        when(dispatcher.findUserByPhone("9000000001")).thenReturn(Optional.empty());
        when(dispatcher.alertPhone(eq("9000000001"), contains("Arjun"))).thenReturn(true);

        sender.onAlertRequested(new GuardianAlertRequested(7L));

        assertThat(entry.getOutcome()).isEqualTo(EscalationOutcome.PENDING);
        verify(escalationRepo).save(entry);
    }

    @Test
    @DisplayName("an alert nobody accepted is recorded as failed, not pending")
    void recordsFailureWhenNothingAccepts() {
        EscalationLog entry = attempt(EscalationMethod.SMS);
        when(dispatcher.findUserByPhone("9000000001")).thenReturn(Optional.empty());
        when(dispatcher.alertPhone(anyString(), anyString())).thenReturn(false);

        sender.onAlertRequested(new GuardianAlertRequested(7L));

        assertThat(entry.getOutcome()).isEqualTo(EscalationOutcome.CALL_FAILED);
    }

    @Test
    @DisplayName("an unplaced IVR call gets no call SID and falls back to SMS")
    void unplacedCallFallsBackToSms() {
        EscalationLog entry = attempt(EscalationMethod.IVR_CALL);
        when(exotelClient.ivrCall(eq("9000000001"), anyString()))
                .thenReturn(new ExotelClient.CallResult(false, null, ExotelClient.NOT_CONFIGURED, "not configured"));
        when(dispatcher.findUserByPhone("9000000001")).thenReturn(Optional.empty());
        when(dispatcher.alertPhone(anyString(), anyString())).thenReturn(true);

        sender.onAlertRequested(new GuardianAlertRequested(7L));

        assertThat(entry.getIvrCallSid()).isNull();
        assertThat(entry.getOutcome()).isEqualTo(EscalationOutcome.CALL_FAILED);
        assertThat(entry.getRemarks()).contains("Message sent instead");
    }

    @Test
    @DisplayName("a placed IVR call stores the provider's SID and sends no SMS")
    void placedCallStoresProviderSid() {
        EscalationLog entry = attempt(EscalationMethod.IVR_CALL);
        when(exotelClient.ivrCall(eq("9000000001"), anyString()))
                .thenReturn(new ExotelClient.CallResult(true, "abc123", "QUEUED", null));

        sender.onAlertRequested(new GuardianAlertRequested(7L));

        assertThat(entry.getIvrCallSid()).isEqualTo("abc123");
        verify(dispatcher, never()).alertPhone(anyString(), anyString());
    }

    @Test
    @DisplayName("the sweep escalates only requests whose last attempt has timed out")
    void sweepEscalatesOnlyTimedOutRequests() {
        LocalDateTime now = LocalDateTime.now();
        ChildExitRequest fresh = ChildExitRequest.builder().id(11L).escalationTimeoutSeconds(60)
                .requestedAt(now.minusSeconds(10)).build();
        when(exitRepo.findPendingRequests()).thenReturn(List.of(request, fresh));
        when(escalationRepo.findByExitRequestIdOrderByAttemptNumber(10L)).thenReturn(List.of(
                EscalationLog.builder().initiatedAt(now.minusSeconds(90)).build()));
        when(escalationRepo.findByExitRequestIdOrderByAttemptNumber(11L)).thenReturn(List.of());

        new ExitEscalationScheduler(exitRepo, escalationRepo, stateMachine).sweep(now);

        verify(stateMachine).processTimeout(10L);
        verify(stateMachine, never()).processTimeout(11L);
        verify(stateMachine, never()).guardianRespond(any(), any(), any(), org.mockito.ArgumentMatchers.anyBoolean());
    }
}
