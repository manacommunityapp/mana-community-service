package com.manacommunity.api.unit.sync;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.communityops.pass.DigitalPassRepository;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.schoolbus.entity.BusTripLog;
import com.manacommunity.api.schoolbus.entity.RegisteredChild;
import com.manacommunity.api.schoolbus.repository.BusTripLogRepository;
import com.manacommunity.api.schoolbus.repository.RegisteredChildRepository;
import com.manacommunity.api.sync.*;
import com.manacommunity.api.sync.SyncEnums.SyncEntityType;
import com.manacommunity.api.sync.SyncEnums.SyncOperation;
import com.manacommunity.api.sync.SyncEnums.SyncStatus;
import com.manacommunity.api.sync.dto.SyncDtos.*;
import com.manacommunity.api.sync.engine.DeltaSyncEngine;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.visitor.entity.VisitorPass;
import com.manacommunity.api.visitor.repository.VisitorAuditLogRepository;
import com.manacommunity.api.visitor.repository.VisitorPassRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("Gate Offline Resilience, School-Bus Rush Reconciliation & Anti-Replay Tests")
class GateOfflineResilienceTest {

    @Mock private SyncChangeLogRepository changeLogRepository;
    @Mock private SyncCheckpointRepository checkpointRepository;
    @Mock private AppUserRepository userRepository;
    @Mock private CommunityRepository communityRepository;
    @Mock private GateOfflineDeviceRepository deviceRepository;
    @Mock private GateEntryAuditRepository auditRepository;
    @Mock private VisitorPassRepository visitorPassRepository;
    @Mock private VisitorAuditLogRepository visitorAuditLogRepository;
    @Mock private DigitalPassRepository digitalPassRepository;
    @Mock private RegisteredChildRepository registeredChildRepository;
    @Mock private BusTripLogRepository busTripLogRepository;

    private DeltaSyncEngine deltaEngine;
    private GateOfflineSecurityService securityService;
    private OfflineSyncServiceImpl syncService;

    private Community community;
    private AppUser guard;
    private GateOfflineDevice tablet;

    @BeforeEach
    void setUp() {
        community = Community.builder().id(1L).name("Mana Enclave").build();
        guard = AppUser.builder().id(55L).fullName("Gate Guard").community(community).build();
        tablet = GateOfflineDevice.builder()
                .id(7L)
                .community(community)
                .deviceId("tablet-gate-a")
                .gateName("Main School Gate")
                .signingSecret("0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef")
                .status("ACTIVE")
                .lastSeq(0L)
                .rosterVersion(1L)
                .build();

        deltaEngine = new DeltaSyncEngine();
        securityService = new GateOfflineSecurityService(
                deviceRepository,
                auditRepository,
                communityRepository,
                visitorPassRepository,
                visitorAuditLogRepository,
                digitalPassRepository,
                registeredChildRepository,
                busTripLogRepository,
                new ObjectMapper()
        );
        syncService = new OfflineSyncServiceImpl(
                changeLogRepository,
                checkpointRepository,
                userRepository,
                communityRepository,
                deltaEngine
        );
        ReflectionTestUtils.setField(syncService, "gateDeviceRepository", deviceRepository);
        ReflectionTestUtils.setField(syncService, "gateAuditRepository", auditRepository);
        ReflectionTestUtils.setField(syncService, "gateSecurityService", securityService);
    }

    @Test
    @DisplayName("Reconciles 40 offline school-bus approvals cleanly in batch order")
    void reconciles40OfflineSchoolBusEntriesCleanly() {
        when(userRepository.findById(55L)).thenReturn(Optional.of(guard));
        when(communityRepository.findById(1L)).thenReturn(Optional.of(community));
        when(deviceRepository.findByCommunityIdAndDeviceId(1L, "tablet-gate-a")).thenReturn(Optional.of(tablet));
        when(checkpointRepository.findByUserIdAndDeviceId(55L, "tablet-gate-a")).thenReturn(Optional.empty());
        when(changeLogRepository.findByClientMutationId(anyString())).thenReturn(Optional.empty());
        when(auditRepository.existsByCommunityIdAndPassNonce(eq(1L), anyString())).thenReturn(false);
        when(auditRepository.findByDeviceIdAndClientMutationId(eq("tablet-gate-a"), anyString())).thenReturn(Optional.empty());

        Map<Long, RegisteredChild> children = new HashMap<>();
        for (long i = 1; i <= 40; i++) {
            children.put(i, RegisteredChild.builder()
                    .id(i).name("Student " + i).community(community).busId(12L).status("ACTIVE").build());
        }
        when(registeredChildRepository.findById(anyLong())).thenAnswer(inv -> Optional.ofNullable(children.get(inv.<Long>getArgument(0))));
        when(busTripLogRepository.findByChildIdAndTripDate(anyLong(), any(LocalDate.class))).thenReturn(Optional.empty());
        when(busTripLogRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(auditRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(deviceRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        final long[] idSeq = {100L};
        when(changeLogRepository.save(any())).thenAnswer(inv -> {
            SyncChangeLog l = inv.getArgument(0);
            l.setId(idSeq[0]++);
            return l;
        });

        List<ClientMutationItem> mutations = new ArrayList<>();
        LocalDateTime baseTime = LocalDateTime.now().minusMinutes(15);
        for (long i = 1; i <= 40; i++) {
            String mutId = "mut-bus-" + i;
            String passCode = "SB-" + i + "-12";
            String nonce = passCode + "-step-" + i;
            String sig = GateOfflineSecurityService.hmacSha256(
                    tablet.getSigningSecret(),
                    "tablet-gate-a|" + mutId + "|" + i + "|SCHOOL_BUS_ENTRY|" + passCode + "|" + nonce);
            mutations.add(ClientMutationItem.builder()
                    .clientMutationId(mutId)
                    .entityType(SyncEntityType.SCHOOL_BUS_ENTRY)
                    .entityId(i)
                    .operation(SyncOperation.UPDATE)
                    .payloadJson("{\"childId\":" + i + ",\"direction\":\"PICKUP\",\"passCode\":\"" + passCode + "\"}")
                    .clientTimestamp(baseTime.plusSeconds(i * 15))
                    .localSeq(i)
                    .passCode(passCode)
                    .passNonce(nonce)
                    .gateName("Main School Gate")
                    .deviceSignature(sig)
                    .build());
        }

        PushSyncBatchResult result = syncService.processPushSync(PushSyncBatchRequest.builder()
                .userId(55L)
                .communityId(1L)
                .deviceId("tablet-gate-a")
                .mutations(mutations)
                .build());

        assertEquals(40, result.getTotalProcessed());
        assertEquals(40, result.getAppliedCount());
        assertEquals(0, result.getConflictCount());
        assertEquals(0, result.getReplayRejectedCount());
        assertEquals(40L, result.getNewCheckpointSeq());
        verify(busTripLogRepository, times(40)).save(any(BusTripLog.class));
        verify(auditRepository, times(40)).save(any(GateEntryAudit.class));
    }

    @Test
    @DisplayName("Blocks nonce/sequence/signature replays while preserving offline revoked-pass audit anomalies")
    void blocksReplayAttacksAndLogsRevokedOfflineConflict() {
        when(userRepository.findById(55L)).thenReturn(Optional.of(guard));
        when(communityRepository.findById(1L)).thenReturn(Optional.of(community));
        tablet.setLastSeq(40L);
        when(deviceRepository.findByCommunityIdAndDeviceId(1L, "tablet-gate-a")).thenReturn(Optional.of(tablet));
        when(checkpointRepository.findByUserIdAndDeviceId(55L, "tablet-gate-a")).thenReturn(Optional.empty());
        when(changeLogRepository.findByClientMutationId(anyString())).thenReturn(Optional.empty());
        when(auditRepository.findByDeviceIdAndClientMutationId(eq("tablet-gate-a"), anyString())).thenReturn(Optional.empty());
        when(auditRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(changeLogRepository.save(any())).thenAnswer(inv -> {
            SyncChangeLog l = inv.getArgument(0);
            l.setId(500L);
            return l;
        });

        // 1) Duplicate nonce replay with seq=41
        String sig41 = GateOfflineSecurityService.hmacSha256(
                tablet.getSigningSecret(), "tablet-gate-a|mut-replay-nonce|41|VISITOR_PASS|VP100|nonce-used");
        when(auditRepository.existsByCommunityIdAndPassNonce(1L, "nonce-used")).thenReturn(true);

        // 2) Sequence number this tablet has already used
        lenient().when(auditRepository.existsByCommunityIdAndDeviceIdAndLocalSeqAndSyncStatusNot(
                1L, "tablet-gate-a", 12L, SyncStatus.REJECTED_REPLAY)).thenReturn(true);
        String sig12 = GateOfflineSecurityService.hmacSha256(
                tablet.getSigningSecret(), "tablet-gate-a|mut-replay-seq|12|VISITOR_PASS|VP101|nonce-fresh-1");
        when(auditRepository.existsByCommunityIdAndPassNonce(1L, "nonce-fresh-1")).thenReturn(false);

        // 3) Forged tablet signature
        when(auditRepository.existsByCommunityIdAndPassNonce(1L, "nonce-fresh-2")).thenReturn(false);

        // 4) Offline approval of pass that was REVOKED/REJECTED mid-outage -> logged as anomaly + preserved
        String sig42 = GateOfflineSecurityService.hmacSha256(
                tablet.getSigningSecret(), "tablet-gate-a|mut-revoked|42|VISITOR_PASS|VP999|nonce-fresh-3");
        when(auditRepository.existsByCommunityIdAndPassNonce(1L, "nonce-fresh-3")).thenReturn(false);
        VisitorPass revokedPass = VisitorPass.builder()
                .id(999L).passCode("VP999").visitorName("Parent Guest").community(community)
                .status(VisitorPass.PassStatus.REJECTED).build();
        when(visitorPassRepository.findById(999L)).thenReturn(Optional.of(revokedPass));

        PushSyncBatchResult res = syncService.processPushSync(PushSyncBatchRequest.builder()
                .userId(55L)
                .communityId(1L)
                .deviceId("tablet-gate-a")
                .mutations(List.of(
                        ClientMutationItem.builder()
                                .clientMutationId("mut-replay-nonce").entityType(SyncEntityType.VISITOR_PASS)
                                .entityId(100L).operation(SyncOperation.UPDATE).payloadJson("{\"action\":\"CHECK_IN\"}")
                                .clientTimestamp(LocalDateTime.now()).localSeq(41L).passCode("VP100")
                                .passNonce("nonce-used").deviceSignature(sig41).build(),
                        ClientMutationItem.builder()
                                .clientMutationId("mut-replay-seq").entityType(SyncEntityType.VISITOR_PASS)
                                .entityId(101L).operation(SyncOperation.UPDATE).payloadJson("{\"action\":\"CHECK_IN\"}")
                                .clientTimestamp(LocalDateTime.now()).localSeq(12L).passCode("VP101")
                                .passNonce("nonce-fresh-1").deviceSignature(sig12).build(),
                        ClientMutationItem.builder()
                                .clientMutationId("mut-bad-sig").entityType(SyncEntityType.VISITOR_PASS)
                                .entityId(102L).operation(SyncOperation.UPDATE).payloadJson("{\"action\":\"CHECK_IN\"}")
                                .clientTimestamp(LocalDateTime.now()).localSeq(41L).passCode("VP102")
                                .passNonce("nonce-fresh-2").deviceSignature("forged-bad-hex").build(),
                        ClientMutationItem.builder()
                                .clientMutationId("mut-revoked").entityType(SyncEntityType.VISITOR_PASS)
                                .entityId(999L).operation(SyncOperation.UPDATE).payloadJson("{\"action\":\"CHECK_IN\"}")
                                .clientTimestamp(LocalDateTime.now()).localSeq(42L).passCode("VP999")
                                .passNonce("nonce-fresh-3").deviceSignature(sig42).build()
                ))
                .build());

        assertEquals(0, res.getAppliedCount());
        assertEquals(3, res.getReplayRejectedCount());
        assertEquals(1, res.getConflictCount());
        assertEquals(4, res.getAnomalyCount());
        assertEquals(SyncStatus.REJECTED_REPLAY, res.getAcks().get(0).getStatus());
        assertEquals("DUPLICATE_PASS_NONCE_REPLAY", res.getAcks().get(0).getConflictReason());
        assertEquals("STALE_SEQUENCE_REPLAY", res.getAcks().get(1).getConflictReason());
        assertEquals("INVALID_DEVICE_SIGNATURE", res.getAcks().get(2).getConflictReason());
        assertEquals(SyncStatus.CONFLICT_ANOMALY_LOGGED, res.getAcks().get(3).getStatus());
        assertTrue(res.getAcks().get(3).isOfflineOverride());
        assertEquals("PASS_REJECTED_WHILE_OFFLINE", res.getAcks().get(3).getConflictReason());
        // Ensures revoked pass stayed REJECTED and was not reverted to CHECKED_IN
        assertEquals(VisitorPass.PassStatus.REJECTED, revokedPass.getStatus());
    }

    @Test
    @DisplayName("A tablet cannot rename the gate an admin assigned to it")
    void registrationKeepsAssignedGate() {
        tablet.setGateName("North Gate");
        tablet.setGateAssignedAt(LocalDateTime.now());
        when(communityRepository.findById(1L)).thenReturn(Optional.of(community));
        when(deviceRepository.findByCommunityIdAndDeviceId(1L, "tablet-gate-a")).thenReturn(Optional.of(tablet));
        when(deviceRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        SignedGateRosterBundle bundle = securityService.registerDeviceAndBuildRoster(1L, "tablet-gate-a", "Main Gate");

        assertEquals("North Gate", bundle.getGateName());
        assertTrue(bundle.isGateAssigned());
    }

    @Test
    @DisplayName("Offline entries are recorded at the tablet's assigned gate and under the syncing guard")
    void offlineEntryUsesAssignedGate() {
        tablet.setGateName("North Gate");
        tablet.setGateAssignedAt(LocalDateTime.now());
        VisitorPass pass = VisitorPass.builder().id(7L).passCode("VP-7").visitorName("Ravi").community(community)
                .status(VisitorPass.PassStatus.APPROVED).build();
        when(visitorPassRepository.findById(7L)).thenReturn(Optional.of(pass));
        when(auditRepository.findByDeviceIdAndClientMutationId(anyString(), anyString())).thenReturn(Optional.empty());

        securityService.reconcileGateMutation(community, guard, tablet, "tablet-gate-a", ClientMutationItem.builder()
                .clientMutationId("m1").entityType(SyncEntityType.VISITOR_PASS).entityId(7L)
                .operation(SyncOperation.UPDATE).payloadJson("{\"action\":\"CHECK_IN\"}")
                .clientTimestamp(LocalDateTime.now()).passCode("VP-7").gateName("Main Gate").build());

        assertEquals("North Gate", pass.getGateIn());
        assertEquals("Gate Guard", pass.getGuardIn());
        verify(auditRepository).save(argThat((GateEntryAudit a) -> "North Gate".equals(a.getGateName())));
    }

    /** Lets one check-in of pass 7 be pushed from the given tablet. */
    private VisitorPass stubPush(GateOfflineDevice device) {
        lenient().when(userRepository.findById(55L)).thenReturn(Optional.of(guard));
        lenient().when(communityRepository.findById(1L)).thenReturn(Optional.of(community));
        lenient().when(deviceRepository.findByCommunityIdAndDeviceId(1L, "tablet-gate-a")).thenReturn(Optional.ofNullable(device));
        lenient().when(checkpointRepository.findByUserIdAndDeviceId(any(), any())).thenReturn(Optional.empty());
        lenient().when(changeLogRepository.findByClientMutationId(anyString())).thenReturn(Optional.empty());
        lenient().when(auditRepository.findByDeviceIdAndClientMutationId(anyString(), anyString())).thenReturn(Optional.empty());
        lenient().doAnswer(inv -> {
            SyncChangeLog l = inv.getArgument(0);
            l.setId(500L);
            return l;
        }).when(changeLogRepository).save(any());
        VisitorPass pass = VisitorPass.builder().id(7L).passCode("VP-7").visitorName("Ravi").community(community)
                .status(VisitorPass.PassStatus.APPROVED).build();
        lenient().when(visitorPassRepository.findById(7L)).thenReturn(Optional.of(pass));
        return pass;
    }

    private MutationSyncAck pushCheckIn(long seq, String secret) {
        String signature = secret == null ? null : GateOfflineSecurityService.hmacSha256(
                secret, "tablet-gate-a|m" + seq + "|" + seq + "|VISITOR_PASS|VP-7|n" + seq);
        return syncService.processPushSync(PushSyncBatchRequest.builder()
                .userId(55L).communityId(1L).deviceId("tablet-gate-a")
                .mutations(List.of(ClientMutationItem.builder()
                        .clientMutationId("m" + seq).entityType(SyncEntityType.VISITOR_PASS).entityId(7L)
                        .operation(SyncOperation.UPDATE).payloadJson("{\"action\":\"CHECK_IN\"}")
                        .clientTimestamp(LocalDateTime.now()).localSeq(seq).passCode("VP-7").passNonce("n" + seq)
                        .deviceSignature(signature).build()))
                .build()).getAcks().get(0);
    }

    @Test
    @DisplayName("An earlier guard's entries are accepted after a later guard has already synced")
    void acceptsLateEntriesAfterShiftChange() {
        tablet.setLastSeq(40L);
        VisitorPass pass = stubPush(tablet);

        assertEquals(SyncStatus.APPLIED, pushCheckIn(12L, tablet.getSigningSecret()).getStatus());
        assertEquals(VisitorPass.PassStatus.CHECKED_IN, pass.getStatus());
        assertEquals(40L, tablet.getLastSeq());
    }

    @Test
    @DisplayName("Unsigned entries are refused, and kept for review, whether or not the tablet is registered")
    void refusesUnsignedEntries() {
        for (GateOfflineDevice device : Arrays.asList(tablet, null)) {
            VisitorPass pass = stubPush(device);
            MutationSyncAck ack = pushCheckIn(1L, null);
            assertEquals(SyncStatus.REJECTED_REPLAY, ack.getStatus());
            assertEquals("INVALID_DEVICE_SIGNATURE", ack.getConflictReason());
            assertEquals(VisitorPass.PassStatus.APPROVED, pass.getStatus());
        }
        verify(auditRepository, times(2)).save(argThat((GateEntryAudit a) -> !a.isResolved()));
    }

    @Test
    @DisplayName("An unregistered tablet is refused even with a signature")
    void refusesUnregisteredTablet() {
        VisitorPass pass = stubPush(null);
        assertEquals(SyncStatus.REJECTED_REPLAY, pushCheckIn(1L, "made-up-key").getStatus());
        assertEquals(VisitorPass.PassStatus.APPROVED, pass.getStatus());
    }

    @Test
    @DisplayName("A blocked tablet gets no pass list and its entries go to review")
    void blockedTablet() {
        tablet.setStatus(GateOfflineDevice.BLOCKED);
        VisitorPass pass = stubPush(tablet);

        assertThrows(GateTabletBlockedException.class,
                () -> securityService.registerDeviceAndBuildRoster(1L, "tablet-gate-a", "Main Gate"));
        assertThrows(GateTabletBlockedException.class, () -> securityService.getSignedRoster(1L, "tablet-gate-a"));
        assertEquals("DEVICE_REVOKED_OR_SUSPENDED", pushCheckIn(1L, tablet.getSigningSecret()).getConflictReason());
        assertEquals(VisitorPass.PassStatus.APPROVED, pass.getStatus());
    }

    @Test
    @DisplayName("Roster pass times say which time zone they are in")
    void rosterTimesCarryTheirZone() {
        LocalDateTime created = LocalDateTime.of(2026, 12, 20, 9, 0);
        when(deviceRepository.findByCommunityIdAndDeviceId(1L, "tablet-gate-a")).thenReturn(Optional.of(tablet));
        when(visitorPassRepository.findByCommunityIdOrderByCreatedAtDesc(1L)).thenReturn(List.of(VisitorPass.builder()
                .id(7L).passCode("VP-7").status(VisitorPass.PassStatus.APPROVED).createdAt(created).expectedAt(created).build()));
        when(registeredChildRepository.findByCommunityIdAndStatus(1L, "ACTIVE")).thenReturn(List.of(
                RegisteredChild.builder().id(1L).name("Aarav").community(community).status("ACTIVE").build()));

        List<SignedPreAuthEntryDto> entries = securityService.getSignedRoster(1L, "tablet-gate-a").getEntries();

        java.time.ZoneId zone = java.time.ZoneId.systemDefault();
        assertEquals(created.atZone(zone).toInstant(), java.time.OffsetDateTime.parse(entries.get(0).getValidFrom()).toInstant());
        assertEquals(created.plusHours(12).atZone(zone).toInstant(), java.time.OffsetDateTime.parse(entries.get(0).getValidUntil()).toInstant());
        assertDoesNotThrow(() -> java.time.OffsetDateTime.parse(entries.get(1).getValidUntil()));
    }

    @Test
    @DisplayName("A tablet cannot record a child or digital pass from another community")
    void refusesOtherCommunitysPasses() {
        Community other = Community.builder().id(2L).build();
        when(registeredChildRepository.findById(3L)).thenReturn(Optional.of(
                RegisteredChild.builder().id(3L).community(other).status("ACTIVE").build()));
        when(digitalPassRepository.findById(3L)).thenReturn(Optional.of(
                com.manacommunity.api.communityops.pass.DigitalPass.builder().id(3L).communityId(2L).build()));

        for (SyncEntityType type : List.of(SyncEntityType.SCHOOL_BUS_ENTRY, SyncEntityType.DIGITAL_PASS)) {
            var outcome = securityService.reconcileGateMutation(community, guard, tablet, "tablet-gate-a",
                    ClientMutationItem.builder().clientMutationId("x-" + type).entityType(type).entityId(3L)
                            .operation(SyncOperation.UPDATE).payloadJson("{}").clientTimestamp(LocalDateTime.now()).build());
            assertEquals("CROSS_COMMUNITY_PASS_REJECTED", outcome.conflictReason());
        }
        verify(busTripLogRepository, never()).save(any());
        verify(digitalPassRepository, never()).save(any());
    }

    private GateEntryAudit refused(long id, long passId) {
        return GateEntryAudit.builder().id(id).community(community).entityType(SyncEntityType.VISITOR_PASS).entityId(passId)
                .guardUserId(55L).action("CHECK_OUT").syncStatus(SyncStatus.REJECTED_REPLAY).occurredAt(LocalDateTime.now()).build();
    }

    @Test
    @DisplayName("The review list names the visitor and guard, but never another community's visitor")
    void reviewListNamesPeople() {
        when(auditRepository.findTop200ByCommunityIdAndResolvedFalseAndSyncStatusInOrderByReconciledAtDesc(eq(1L), any()))
                .thenReturn(List.of(refused(1, 7), refused(2, 8)));
        when(visitorPassRepository.findAllById(any())).thenReturn(List.of(
                VisitorPass.builder().id(7L).visitorName("Ravi").community(community).build(),
                VisitorPass.builder().id(8L).visitorName("Secret").community(Community.builder().id(2L).build()).build()));
        when(userRepository.findAllById(any())).thenReturn(List.of(guard));

        List<GateAnomalyDto> list = syncService.getUnresolvedGateAnomalies(1L);

        assertEquals("Ravi", list.get(0).getSubjectName());
        assertEquals("Gate Guard", list.get(0).getGuardName());
        assertEquals("CHECK_OUT", list.get(0).getAction());
        assertNull(list.get(1).getSubjectName());
    }

    @Test
    @DisplayName("Reviewing records who and why once, only within the community")
    void reviewsOnce() {
        GateEntryAudit audit = refused(1, 7);
        when(auditRepository.findById(1L)).thenReturn(Optional.of(audit));
        when(auditRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        assertThrows(IllegalArgumentException.class, () -> securityService.resolveAnomaly(2L, 1L, 9L, "x"));
        assertTrue(securityService.resolveAnomaly(1L, 1L, 9L, "  " + "n".repeat(600)).isResolved());
        assertEquals(500, audit.getResolutionNote().length());
        securityService.resolveAnomaly(1L, 1L, 10L, "again");
        assertEquals(9L, audit.getResolvedBy());
    }

    @Test
    @DisplayName("A refused exit is kept as an exit")
    void keepsWhetherTheVisitorWasLeaving() {
        when(auditRepository.findByDeviceIdAndClientMutationId(anyString(), anyString())).thenReturn(Optional.empty());
        securityService.recordReplayRejectionAudit(community, guard, tablet, "tablet-gate-a", ClientMutationItem.builder()
                .clientMutationId("m1").entityType(SyncEntityType.VISITOR_PASS).entityId(7L)
                .payloadJson("{\"action\":\"CHECK_OUT\"}").build(), "INVALID_DEVICE_SIGNATURE");
        verify(auditRepository).save(argThat((GateEntryAudit a) -> "CHECK_OUT".equals(a.getAction())));
    }

    @Test
    @DisplayName("The office can record what really happened for a refused visitor entry, but never for a replay")
    void officeRecordsTheRealEntryOrExit() {
        when(auditRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        LocalDateTime when = LocalDateTime.now().minusHours(2);

        // Let in offline although the pass had expired: the entry is recorded at the time and gate it happened.
        VisitorPass expired = VisitorPass.builder().id(7L).visitorName("Ravi").community(community).status(VisitorPass.PassStatus.EXPIRED).build();
        GateEntryAudit letIn = GateEntryAudit.builder().id(1L).community(community).entityType(SyncEntityType.VISITOR_PASS).entityId(7L)
                .action("CHECK_IN").gateName("North Gate").syncStatus(SyncStatus.CONFLICT_ANOMALY_LOGGED)
                .conflictReason("PASS_EXPIRED_WHILE_OFFLINE").occurredAt(when).build();
        when(auditRepository.findById(1L)).thenReturn(Optional.of(letIn));
        when(visitorPassRepository.findById(7L)).thenReturn(Optional.of(expired));
        assertTrue(securityService.recordFromAnomaly(1L, 1L, 9L, "Asha", null).isResolved());
        assertEquals(VisitorPass.PassStatus.CHECKED_IN, expired.getStatus());
        assertEquals(when, expired.getCheckedInAt());
        assertEquals("North Gate", expired.getGateIn());
        assertEquals("Asha (recorded later)", expired.getGuardIn());
        verify(visitorAuditLogRepository).save(argThat(log -> "OFFICE_RECORDED_ENTRY".equals(log.getAction())));
        assertThrows(IllegalStateException.class, () -> securityService.recordFromAnomaly(1L, 1L, 9L, "Asha", null)); // once only

        // Left, but was never recorded inside.
        VisitorPass approved = VisitorPass.builder().id(8L).visitorName("Meera").community(community).status(VisitorPass.PassStatus.APPROVED).build();
        GateEntryAudit leftUnseen = GateEntryAudit.builder().id(2L).community(community).entityType(SyncEntityType.VISITOR_PASS).entityId(8L)
                .action("CHECK_OUT").gateName("South Gate").syncStatus(SyncStatus.CONFLICT_ANOMALY_LOGGED)
                .conflictReason("CHECKOUT_CONFLICT_STATUS_APPROVED").occurredAt(when).build();
        when(auditRepository.findById(2L)).thenReturn(Optional.of(leftUnseen));
        when(visitorPassRepository.findById(8L)).thenReturn(Optional.of(approved));
        securityService.recordFromAnomaly(1L, 2L, 9L, null, "Seen on CCTV");
        assertEquals(VisitorPass.PassStatus.CHECKED_OUT, approved.getStatus());
        assertEquals("South Gate", approved.getGateOut());
        assertEquals("Seen on CCTV", leftUnseen.getResolutionNote());

        // A replay, or another society's audit, cannot be turned into an entry.
        GateEntryAudit replay = GateEntryAudit.builder().id(3L).community(community).entityType(SyncEntityType.VISITOR_PASS).entityId(7L)
                .action("CHECK_IN").syncStatus(SyncStatus.REJECTED_REPLAY).conflictReason("DUPLICATE_PASS_NONCE_REPLAY").occurredAt(when).build();
        when(auditRepository.findById(3L)).thenReturn(Optional.of(replay));
        assertThrows(IllegalStateException.class, () -> securityService.recordFromAnomaly(1L, 3L, 9L, null, null));
        assertThrows(IllegalArgumentException.class, () -> securityService.recordFromAnomaly(2L, 2L, 9L, null, null));
    }

    @Test
    @DisplayName("The offline OTP list is signed as the tablet checks it: by pass, in pass order")
    void otpListCanonicalMatchesTheTablet() {
        String canonical = GateOfflineSecurityService.buildOtpCanonical(1L, "tab", 3L, 1000L, List.of(
                com.manacommunity.api.sync.dto.SyncDtos.OfflineOtpDto.builder().entityId(7L).otpHash("h7").build(),
                com.manacommunity.api.sync.dto.SyncDtos.OfflineOtpDto.builder().entityId(5L).otpHash("h5").build()));
        // packages/shared/__tests__/services/offlineOtp.test.ts signs the same text.
        assertEquals("1|tab|3|1000|otp|5~h5;7~h7", canonical);
        assertEquals("1|tab|3|1000|otp|", GateOfflineSecurityService.buildOtpCanonical(1L, "tab", 3L, 1000L, List.of()));
    }

    @Test
    @DisplayName("A new tablet is kept waiting for approval and gets no key or pass list until then")
    void newTabletWaitsForApproval() {
        when(communityRepository.findById(1L)).thenReturn(Optional.of(community));
        when(deviceRepository.findByCommunityIdAndDeviceId(1L, "tablet-new")).thenReturn(Optional.empty());
        when(deviceRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        assertThrows(GateTabletPendingException.class,
                () -> securityService.registerDeviceAndBuildRoster(1L, "tablet-new", "Main Gate"));
        verify(deviceRepository).save(argThat(d -> "tablet-new".equals(d.getDeviceId()) && d.isPending()));

        GateOfflineDevice waiting = GateOfflineDevice.builder().community(community).deviceId("tablet-new")
                .gateName("Main Gate").signingSecret("s").status(GateOfflineDevice.PENDING).build();
        when(deviceRepository.findByCommunityIdAndDeviceId(1L, "tablet-new")).thenReturn(Optional.of(waiting));
        assertThrows(GateTabletPendingException.class, () -> securityService.getSignedRoster(1L, "tablet-new"));
    }
}
