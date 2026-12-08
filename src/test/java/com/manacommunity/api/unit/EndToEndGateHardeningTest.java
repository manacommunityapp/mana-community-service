package com.manacommunity.api.unit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.devices.entity.SmartDevice;
import com.manacommunity.api.devices.repository.SmartDeviceRepository;
import com.manacommunity.api.exception.InvalidStateTransitionException;
import com.manacommunity.api.gate.adapter.BarrierCommand;
import com.manacommunity.api.gate.adapter.HardwareType;
import com.manacommunity.api.gate.service.GateHardwareDispatcher;
import com.manacommunity.api.iot.edge.entity.PrepaidMeterAccount;
import com.manacommunity.api.iot.edge.repository.PrepaidMeterAccountRepository;
import com.manacommunity.api.iot.edge.service.PrepaidMeterDeductionService;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.model.NotificationType;
import com.manacommunity.api.model.ReferenceType;
import com.manacommunity.api.parking.anpr.controller.AnprGateController;
import com.manacommunity.api.parking.anpr.dto.AnprWebhookPayload;
import com.manacommunity.api.parking.anpr.dto.AnprWebhookResponse;
import com.manacommunity.api.parking.anpr.entity.AnprGateEvent;
import com.manacommunity.api.parking.anpr.service.AnprGateService;
import com.manacommunity.api.platform.outbox.CentralOutboxEventListener;
import com.manacommunity.api.platform.outbox.OutboxEventRelayed;
import com.manacommunity.api.repository.NotificationRepository;
import com.manacommunity.api.securityops.entity.CommunitySecurityRecord;
import com.manacommunity.api.securityops.repository.CommunitySecurityRecordRepository;
import com.manacommunity.api.service.ExpoPushService;
import com.manacommunity.api.service.NotificationManagementService;
import com.manacommunity.api.telephony.intercom.service.IntercomGatewayService;
import com.manacommunity.api.telephony.intercom.service.VoipSignalingOrchestratorImpl;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.service.LoggedInUserService;
import com.manacommunity.api.visitor.security.QrReplayGuardService;
import com.manacommunity.platform.websocket.IoTAlertsRedisPublisher;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class EndToEndGateHardeningTest {

    @Test
    void qrReplayGuardTryClaimIsAtomicAndRejectsReplay() {
        QrReplayGuardService guard = new QrReplayGuardService();
        assertTrue(guard.tryClaim("jti-abc-123", 120));
        assertFalse(guard.tryClaim("jti-abc-123", 120));
        assertTrue(guard.isAlreadyUsed("jti-abc-123"));
    }

    @Test
    void anprWebhookFailsClosedInProdWhenApiKeyNotConfigured() {
        AnprGateService anprService = mock(AnprGateService.class);
        LoggedInUserService loggedIn = mock(LoggedInUserService.class);
        AnprGateController controller = new AnprGateController(anprService, loggedIn);

        Environment prodEnv = mock(Environment.class);
        when(prodEnv.getActiveProfiles()).thenReturn(new String[]{"prod"});
        ReflectionTestUtils.setField(controller, "environment", prodEnv);
        ReflectionTestUtils.setField(controller, "configuredApiKey", "");

        AnprWebhookPayload payload = new AnprWebhookPayload(
                null, "GATE_1", "IN", "KA01AB1234", 0.99, "DETECTED", null, "vision");

        ResponseEntity<?> resp = controller.handleWebhook(null, 1L, payload);
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, resp.getStatusCode());
        verifyNoInteractions(anprService);

        ReflectionTestUtils.setField(controller, "configuredApiKey", "super-secret");
        ResponseEntity<?> wrongKeyResp = controller.handleWebhook("wrong", 1L, payload);
        assertEquals(HttpStatus.UNAUTHORIZED, wrongKeyResp.getStatusCode());

        when(anprService.processWebhook(1L, payload)).thenReturn(
                new AnprWebhookResponse(1L, "KA01AB1234", AnprGateEvent.BarrierAction.OPEN, "Test", "ok"));
        ResponseEntity<?> okResp = controller.handleWebhook("super-secret", 1L, payload);
        assertEquals(HttpStatus.OK, okResp.getStatusCode());
    }

    @Test
    void centralOutboxListenerDispatchesFallbackPushForVisitorArrived() {
        NotificationManagementService notifSvc = mock(NotificationManagementService.class);
        NotificationRepository notifRepo = mock(NotificationRepository.class);
        ExpoPushService expoPush = mock(ExpoPushService.class);

        CentralOutboxEventListener listener = new CentralOutboxEventListener(notifSvc, notifRepo, new ObjectMapper());
        ReflectionTestUtils.setField(listener, "expoPushService", expoPush);

        when(notifRepo.existsByUserIdAndReferenceTypeAndReferenceIdAndType(
                anyLong(), eq(ReferenceType.VISITOR_PASS), eq(99L), eq(NotificationType.VISITOR_PENDING)))
                .thenReturn(false);

        OutboxEventRelayed event = new OutboxEventRelayed(
                "VisitorArrived", "VISITOR_PASS", "99", 5L,
                Map.of("passId", 99L, "visitorName", "Ravi", "flatNumber", "A-101",
                        "purpose", "Delivery", "residentIds", List.of(10L, 11L), "pushDispatched", false));

        listener.onOutboxEventRelayed(event);

        verify(notifSvc, times(2)).createNotification(
                anyLong(), eq(NotificationType.VISITOR_PENDING), any(), anyString(), anyString(),
                eq("/visitors"), eq(ReferenceType.VISITOR_PASS), eq(99L), any(), isNull(), eq(5L));
        verify(expoPush).sendToUsers(eq(List.of(10L, 11L)), anyString(), contains("Ravi"), anyMap(), eq("default"));
    }

    @Test
    void prepaidMeterDispatchesDisconnectAndReconnectRelayEvents() {
        PrepaidMeterAccountRepository repo = mock(PrepaidMeterAccountRepository.class);
        IoTAlertsRedisPublisher publisher = mock(IoTAlertsRedisPublisher.class);
        PrepaidMeterDeductionService svc = new PrepaidMeterDeductionService(repo);
        ReflectionTestUtils.setField(svc, "iotAlertsRedisPublisher", publisher);

        PrepaidMeterAccount account = PrepaidMeterAccount.builder()
                .id(1L).meterId(501L).communityId(2L).unitNumber("B-204")
                .balance(new BigDecimal("10.00")).lowBalanceThreshold(new BigDecimal("50.00"))
                .ratePerUnit(new BigDecimal("10.00")).lastSequenceNumber(1L).active(true)
                .lowBalanceAlertSent(false).isDisconnected(false).build();

        when(repo.findByMeterIdForUpdate(501L)).thenReturn(Optional.of(account));
        when(repo.findByMeterId(501L)).thenReturn(Optional.of(account));
        when(repo.save(any())).thenAnswer(inv -> inv.getArgument(0));

        var result = svc.processTelemetryReading(501L, 2L, new BigDecimal("2.0"), Instant.now());
        assertTrue(result.disconnected());
        verify(publisher).publishAlert(eq(2L), argThat(p ->
                p instanceof Map<?, ?> m && "DISCONNECT_RELAY".equals(m.get("action"))));

        svc.rechargeAccount(501L, new BigDecimal("500.00"));
        verify(publisher).publishAlert(eq(2L), argThat(p ->
                p instanceof Map<?, ?> m && "RECONNECT_RELAY".equals(m.get("action"))));
    }

    @Test
    void intercomGatewayHandlesInitiateAnswerRaceAndUnlock() {
        SmartDeviceRepository deviceRepo = mock(SmartDeviceRepository.class);
        CommunitySecurityRecordRepository recRepo = mock(CommunitySecurityRecordRepository.class);
        AppUserRepository userRepo = mock(AppUserRepository.class);
        GateHardwareDispatcher dispatcher = mock(GateHardwareDispatcher.class);

        IntercomGatewayService svc = new IntercomGatewayService(
                deviceRepo, recRepo, userRepo, new VoipSignalingOrchestratorImpl());
        ReflectionTestUtils.setField(svc, "gateHardwareDispatcher", dispatcher);

        Community comm = new Community();
        comm.setId(3L);
        AppUser guard = new AppUser();
        guard.setId(1L);
        guard.setFullName("Raju Guard");
        guard.setCommunity(comm);

        AppUser resident1 = new AppUser();
        resident1.setId(21L);
        resident1.setFlatNo("C-301");
        resident1.setCommunity(comm);

        AppUser resident2 = new AppUser();
        resident2.setId(22L);
        resident2.setFlatNo("C-301");
        resident2.setCommunity(comm);

        SmartDevice gateDevice = SmartDevice.builder()
                .id(77L).communityId(3L).deviceName("Main Gate Intercom")
                .deviceType("INTERCOM").location("Main Gate").online(true).build();

        when(deviceRepo.findById(77L)).thenReturn(Optional.of(gateDevice));
        when(userRepo.findByCommunityIdAndFlatNoQuery(3L, "C-301")).thenReturn(List.of(resident1, resident2));

        final CommunitySecurityRecord[] savedHolder = new CommunitySecurityRecord[1];
        when(recRepo.save(any())).thenAnswer(inv -> {
            CommunitySecurityRecord r = inv.getArgument(0);
            if (r.getId() == null) r.setId(400L);
            savedHolder[0] = r;
            return r;
        });
        when(recRepo.findById(400L)).thenAnswer(inv -> Optional.ofNullable(savedHolder[0]));

        var initiated = svc.initiateCall(guard, 77L, "C-301", "Courier", "9999999999", null);
        assertEquals("RINGING", initiated.getStatus());

        var answered = svc.answerCall(resident1, 400L, "ANSWER", false);
        assertEquals("ANSWERED", answered.getStatus());

        // Second household member answering after resident1 must get conflict
        assertThrows(InvalidStateTransitionException.class,
                () -> svc.answerCall(resident2, 400L, "ANSWER", false));

        var unlockResp = svc.performCallAction(resident1, 400L, "UNLOCK_GATE", null, false);
        assertEquals(true, unlockResp.get("success"));
        verify(dispatcher).issueCommand(eq(HardwareType.BOOM_BARRIER),
                argThat((BarrierCommand c) -> "OPEN".equals(c.action()) && Long.valueOf(3L).equals(c.communityId())));
    }
}
