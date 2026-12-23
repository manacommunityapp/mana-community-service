package com.manacommunity.api.clubhouse.service;

import com.manacommunity.api.clubhouse.dto.ClubhouseDtos.*;
import com.manacommunity.api.clubhouse.entity.*;
import com.manacommunity.api.clubhouse.repository.*;
import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.resident.model.CommunityFlat;
import com.manacommunity.api.resident.repository.CommunityFlatRepository;
import com.manacommunity.api.model.Community;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.time.Instant;
import java.time.LocalDate;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

class ClubhousePosServiceTest {

    private ClubhousePosService createServiceWithInMemoryStores(
            Map<Long, FlatTabAccountEntity> accounts,
            Map<UUID, PosTabChallengeEntity> challenges,
            List<PosOrderEntity> orders,
            List<PosDailyBatchEntity> batches) {

        FlatTabAccountRepository accRepo = Mockito.mock(FlatTabAccountRepository.class);
        PosTabChallengeRepository chRepo = Mockito.mock(PosTabChallengeRepository.class);
        PosOrderRepository ordRepo = Mockito.mock(PosOrderRepository.class);
        PosDailyBatchRepository batchRepo = Mockito.mock(PosDailyBatchRepository.class);

        when(accRepo.findBySocietyIdAndFlatId(anyLong(), anyLong())).thenAnswer(inv -> {
            long fid = inv.getArgument(1);
            return Optional.ofNullable(accounts.get(fid));
        });
        when(accRepo.save(any())).thenAnswer(inv -> {
            FlatTabAccountEntity e = inv.getArgument(0);
            accounts.put(e.getFlatId(), e);
            return e;
        });

        when(chRepo.save(any())).thenAnswer(inv -> {
            PosTabChallengeEntity c = inv.getArgument(0);
            challenges.put(c.getChallengeId(), c);
            return c;
        });
        when(chRepo.findById(any())).thenAnswer(inv -> Optional.ofNullable(challenges.get(inv.getArgument(0))));

        when(ordRepo.findBySocietyIdAndClientTxUuid(anyLong(), anyString())).thenAnswer(inv -> {
            String tx = inv.getArgument(1);
            return orders.stream().filter(o -> tx.equals(o.getClientTxUuid())).findFirst();
        });
        when(ordRepo.findTopBySocietyIdOrderByCreatedAtDesc(anyLong())).thenAnswer(inv ->
                orders.isEmpty() ? Optional.empty() : Optional.of(orders.get(orders.size() - 1)));
        when(ordRepo.save(any())).thenAnswer(inv -> {
            PosOrderEntity o = inv.getArgument(0);
            orders.removeIf(existing -> existing.getOrderId().equals(o.getOrderId()));
            orders.add(o);
            return o;
        });
        when(ordRepo.findBySocietyIdAndTerminalIdAndBatchIdIsNullAndOrderedAtBetween(anyLong(), anyString(), any(), any()))
                .thenAnswer(inv -> orders.stream().filter(o -> o.getBatchId() == null).toList());

        when(batchRepo.findTopBySocietyIdAndTerminalIdAndBusinessDateOrderByBatchSeqDesc(anyLong(), anyString(), any()))
                .thenReturn(Optional.empty());
        when(batchRepo.save(any())).thenAnswer(inv -> {
            PosDailyBatchEntity b = inv.getArgument(0);
            batches.add(b);
            return b;
        });

        when(ordRepo.findById(any())).thenAnswer(inv -> orders.stream()
                .filter(o -> o.getOrderId().equals(inv.getArgument(0))).findFirst());

        // Society 1 has flats 1204 ("A - 1204") and 305 ("C - 305"); flat 999 belongs to society 2.
        CommunityFlatRepository flatRepo = Mockito.mock(CommunityFlatRepository.class);
        when(flatRepo.findById(anyLong())).thenAnswer(inv -> {
            long id = inv.getArgument(0);
            if (id == 1204L) return Optional.of(flat(1204L, 1L, "A", "1204"));
            if (id == 305L) return Optional.of(flat(305L, 1L, "C", "305"));
            if (id == 999L) return Optional.of(flat(999L, 2L, "Z", "999"));
            return Optional.empty();
        });

        return new ClubhousePosService(accRepo, chRepo, ordRepo, batchRepo, flatRepo);
    }

    private static CommunityFlat flat(long id, long societyId, String tower, String number) {
        Community community = new Community();
        community.setId(societyId);
        CommunityFlat f = new CommunityFlat();
        f.setId(id);
        f.setCommunity(community);
        f.setTowerBlock(tower);
        f.setFlatNumber(number);
        return f;
    }

    @Test
    void pinLockoutAfterFiveFailuresAndPushChallengeFlow() {
        Map<Long, FlatTabAccountEntity> accounts = new HashMap<>();
        Map<UUID, PosTabChallengeEntity> challenges = new HashMap<>();
        List<PosOrderEntity> orders = new ArrayList<>();
        List<PosDailyBatchEntity> batches = new ArrayList<>();
        ClubhousePosService service = createServiceWithInMemoryStores(accounts, challenges, orders, batches);

        // No PIN set yet: a PIN charge is refused without counting as a wrong guess
        PosOrderRequest noPinYet = new PosOrderRequest(
                1L, 1204L, "Tower A - 1204", "CAFE-POS-1", "Brew & Bean Café",
                "tx-nopin", "Cold Brew x1", 18000L, 900L, "FLAT_TAB", "PIN", "4829", null);
        assertThrows(com.manacommunity.api.exception.InvalidInputException.class, () -> service.authorizeOrder(noPinYet));
        assertEquals(0, accounts.get(1204L).getPinFailedAttempts());

        // The resident sets a PIN; obvious ones are refused
        assertThrows(com.manacommunity.api.exception.InvalidInputException.class, () -> service.setTabPin(1L, 1204L, "1111"));
        assertThrows(com.manacommunity.api.exception.InvalidInputException.class, () -> service.setTabPin(1L, 1204L, "12a4"));
        assertTrue(service.setTabPin(1L, 1204L, "5073").pinSet());

        // Wrong PIN 5 times triggers 15m lockout
        for (int i = 1; i <= 5; i++) {
            PosOrderRequest badReq = new PosOrderRequest(
                    1L, 1204L, "Tower A - 1204", "CAFE-POS-1", "Brew & Bean Café",
                    "tx-bad-" + i, "Cold Brew x1", 18000L, 900L, "FLAT_TAB", "PIN", "9999", null);
            assertThrows(UnauthorizedActionException.class, () -> service.authorizeOrder(badReq));
        }
        assertNotNull(accounts.get(1204L).getPinLockedUntil());

        // Clear lock for push confirmation test on Tower A - 1204
        accounts.get(1204L).setPinLockedUntil(null);
        accounts.get(1204L).setPinFailedAttempts(0);

        PosOrderRequest pushReq = new PosOrderRequest(
                1L, 1204L, "Tower A - 1204", "CAFE-POS-1", "Brew & Bean Café",
                "tx-push-1", "Cappuccino x2", 32000L, 1600L, "FLAT_TAB", "PUSH_CHALLENGE", null, null);
        PosAuthorizationResponse pending = service.authorizeOrder(pushReq);
        assertEquals("CHALLENGE_PENDING", pending.outcome());
        assertEquals(33600L, pending.account().activeHoldsPaise());

        PosAuthorizationResponse captured = service.resolvePushChallenge(
                pending.challenge().challengeId(), new ApproveChallengeRequest("resident_1204", true));
        assertEquals("CAPTURED", captured.outcome());
        assertEquals(0L, captured.account().activeHoldsPaise());
        assertEquals(33600L, captured.account().unbilledTabPaise());
        assertEquals(1, orders.size());

        // The right PIN works once set
        PosOrderRequest goodPin = new PosOrderRequest(
                1L, 1204L, "Tower A - 1204", "CAFE-POS-1", "Brew & Bean Café",
                "tx-pin-ok", "Tea x1", 5000L, 250L, "FLAT_TAB", "PIN", "5073", null);
        assertEquals("CAPTURED", service.authorizeOrder(goodPin).outcome());
    }

    @Test
    void theCounterSeesALapsedRequestAsExpired() {
        Map<Long, FlatTabAccountEntity> accounts = new HashMap<>();
        Map<UUID, PosTabChallengeEntity> challenges = new HashMap<>();
        ClubhousePosService service = createServiceWithInMemoryStores(accounts, challenges, new ArrayList<>(), new ArrayList<>());

        PosAuthorizationResponse pending = service.authorizeOrder(new PosOrderRequest(
                1L, 1205L, "Tower A - 1205", "CAFE-POS-1", "Brew & Bean Café",
                "tx-push-2", "Juice x1", 9000L, 450L, "FLAT_TAB", "PUSH_CHALLENGE", null, null));
        UUID id = pending.challenge().challengeId();
        assertEquals("PENDING", service.getChallenge(id).status());

        challenges.get(id).setExpiresAt(java.time.Instant.now().minusSeconds(5));
        assertEquals("EXPIRED", service.getChallenge(id).status());
    }

    private static OfflineOrderSyncItem offline(String tx, long flatId, String label, long subtotal, long gst, Instant at) {
        return new OfflineOrderSyncItem(tx, flatId, label, "CAFE-POS-1", "Club Café", "Masala Chai x2",
                subtotal, gst, "OFFLINE_QR", at);
    }

    @Test
    void offlineSyncChargesWithinCapHoldsOverrunAndReconcilesOnlyCharged() {
        Map<Long, FlatTabAccountEntity> accounts = new HashMap<>();
        List<PosOrderEntity> orders = new ArrayList<>();
        ClubhousePosService service = createServiceWithInMemoryStores(accounts, new HashMap<>(), orders, new ArrayList<>());

        // ₹10,000 limit with ₹9,200 already unbilled (₹800 left)
        service.getOrProvisionAccount(1L, 1204L, "Tower A - 1204");
        accounts.get(1204L).setUnbilledTabPaise(920_000L);

        OfflineOrderSyncItem item1 = offline("off-uuid-1", 1204L, "Tower A - 1204", 47619L, 2381L, Instant.now());
        OfflineOrderSyncItem item2 = offline("off-uuid-2", 1204L, "Tower A - 1204", 57143L, 2857L, Instant.now());

        OfflineSyncResultDto sync1 = service.syncOfflineOrders(new OfflineSyncBatchRequest(1L, List.of(item1, item2)));
        assertEquals(1, sync1.syncedCount());
        assertEquals(1, sync1.heldForReviewCount());
        assertEquals(1, sync1.overrunFreezeCount(), "kept for older clients");
        assertTrue(sync1.rejected().isEmpty());
        assertEquals(970_000L, accounts.get(1204L).getUnbilledTabPaise(), "the held ₹600 is not charged");
        assertFalse(accounts.get(1204L).isOverdueFrozen(), "a device can't freeze a resident's tab");
        assertEquals("HELD_FOR_REVIEW", orders.stream()
                .filter(o -> "off-uuid-2".equals(o.getClientTxUuid())).findFirst().orElseThrow().getStatus());

        OfflineSyncResultDto replay = service.syncOfflineOrders(new OfflineSyncBatchRequest(1L, List.of(item1)));
        assertEquals(0, replay.syncedCount());
        assertEquals(1, replay.deduplicatedCount());

        PosDailyBatchDto batch = service.closeAndReconcileDailyBatch(
                new ReconcileBatchRequest(1L, "CAFE-POS-1", LocalDate.now(ClubhousePosService.IST).toString()));
        assertEquals(1, batch.orderCount(), "held orders are not settled");
        assertEquals(50_000L, batch.grossPaise());
        PosOrderEntity heldOrder = orders.stream().filter(o -> "off-uuid-2".equals(o.getClientTxUuid())).findFirst().orElseThrow();
        assertEquals("HELD_FOR_REVIEW", heldOrder.getStatus());
        assertNull(heldOrder.getBatchId());
    }

    @Test
    void offlineSyncRefusesFlatsOutsideTheSocietyAndBadItems() {
        Map<Long, FlatTabAccountEntity> accounts = new HashMap<>();
        List<PosOrderEntity> orders = new ArrayList<>();
        ClubhousePosService service = createServiceWithInMemoryStores(accounts, new HashMap<>(), orders, new ArrayList<>());
        Instant now = Instant.now();

        OfflineSyncResultDto res = service.syncOfflineOrders(new OfflineSyncBatchRequest(1L, List.of(
                offline("other-society", 999L, "A - 1204", 1000L, 50L, now),
                offline("no-such-flat", 4242L, "A - 1204", 1000L, 50L, now),
                offline("zero", 1204L, "x", 0L, 0L, now),
                offline("negative", 1204L, "x", -500L, 600L, now),
                offline("future", 1204L, "x", 1000L, 50L, now.plusSeconds(3600)),
                offline("stale", 1204L, "x", 1000L, 50L, now.minusSeconds(8L * 24 * 3600)),
                offline("twice", 305L, "C - 305", 1000L, 50L, now),
                offline("twice", 305L, "C - 305", 1000L, 50L, now))));

        assertEquals(1, res.syncedCount());
        assertEquals(7, res.rejected().size());
        Map<String, String> why = new HashMap<>();
        res.rejected().forEach(r -> why.putIfAbsent(r.clientTxUuid(), r.reason()));
        assertEquals("That flat is not in this society", why.get("other-society"));
        assertEquals("That flat is not in this society", why.get("no-such-flat"));
        assertEquals("Amount must be more than zero", why.get("zero"));
        assertEquals("Amount must be more than zero", why.get("negative"));
        assertEquals("Order time is in the future", why.get("future"));
        assertTrue(why.get("stale").startsWith("Order is older than"));
        assertEquals("This order appears twice in the batch", why.get("twice"));
        assertFalse(accounts.containsKey(999L), "no tab is created for another society's flat");
        assertEquals(1, orders.size());
    }

    @Test
    void offlineSyncUsesTheSocietysUnitLabelNotTheDevices() {
        Map<Long, FlatTabAccountEntity> accounts = new HashMap<>();
        List<PosOrderEntity> orders = new ArrayList<>();
        ClubhousePosService service = createServiceWithInMemoryStores(accounts, new HashMap<>(), orders, new ArrayList<>());

        service.syncOfflineOrders(new OfflineSyncBatchRequest(1L, List.of(
                offline("label", 305L, "Penthouse 1 (VIP)", 1000L, 50L, Instant.now()))));
        assertEquals("C - 305", accounts.get(305L).getUnitCode());
        assertEquals("C - 305", orders.get(0).getUnitCode());
    }

    @Test
    void adminApprovesOrVoidsHeldOfflineOrders() {
        Map<Long, FlatTabAccountEntity> accounts = new HashMap<>();
        List<PosOrderEntity> orders = new ArrayList<>();
        ClubhousePosService service = createServiceWithInMemoryStores(accounts, new HashMap<>(), orders, new ArrayList<>());
        service.getOrProvisionAccount(1L, 1204L, null);
        accounts.get(1204L).setUnbilledTabPaise(920_000L);

        // Both over the ₹1,500 offline cap -> held
        service.syncOfflineOrders(new OfflineSyncBatchRequest(1L, List.of(
                offline("big-1", 1204L, null, 200_000L, 0L, Instant.now()),
                offline("big-2", 1204L, null, 160_000L, 0L, Instant.now()))));
        UUID first = orders.get(0).getOrderId();
        UUID second = orders.get(1).getOrderId();
        assertEquals(1L, service.orderSocietyId(first));

        PosOrderDto approved = service.reviewHeldOrder(first, 1L, new ReviewHeldOrderRequest(true, "Resident confirmed"), 77L);
        assertEquals("CAPTURED", approved.status());
        assertEquals(1_120_000L, accounts.get(1204L).getUnbilledTabPaise());
        assertTrue(accounts.get(1204L).isOverdueFrozen(), "approving past the credit limit freezes further charges");
        PosOrderEntity firstOrder = orders.stream().filter(o -> o.getOrderId().equals(first)).findFirst().orElseThrow();
        assertEquals(77L, firstOrder.getReviewedBy());
        assertEquals("Resident confirmed", firstOrder.getReviewNote());

        PosOrderDto voided = service.reviewHeldOrder(second, 1L, new ReviewHeldOrderRequest(false, null), 77L);
        assertEquals("VOIDED", voided.status());
        assertEquals(1_120_000L, accounts.get(1204L).getUnbilledTabPaise(), "voiding charges nothing");

        assertThrows(com.manacommunity.api.exception.InvalidInputException.class,
                () -> service.reviewHeldOrder(first, 1L, new ReviewHeldOrderRequest(false, null), 77L));
        assertThrows(com.manacommunity.api.exception.ResourceNotFoundException.class,
                () -> service.reviewHeldOrder(second, 2L, new ReviewHeldOrderRequest(true, null), 77L));

        PosDailyBatchDto batch = service.closeAndReconcileDailyBatch(
                new ReconcileBatchRequest(1L, "CAFE-POS-1", LocalDate.now(ClubhousePosService.IST).toString()));
        assertEquals(1, batch.orderCount(), "the approved order is settled, the voided one is not");
        assertEquals(1, batch.offlineOverrunCount());
    }
}
