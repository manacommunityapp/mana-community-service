package com.manacommunity.api.clubhouse.service;

import com.manacommunity.api.clubhouse.dto.ClubhouseDtos.*;
import com.manacommunity.api.clubhouse.entity.*;
import com.manacommunity.api.clubhouse.repository.*;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.resident.model.CommunityFlat;
import com.manacommunity.api.resident.repository.CommunityFlatRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Offline-resilient Clubhouse Café POS, flat-tab credit verification, 2FA PIN/Push challenge,
 * and EOD ERP batch reconciliation service.
 */
@Service
public class ClubhousePosService {

    static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    static final int MAX_PIN_ATTEMPTS = 5;
    static final int PIN_LOCK_MINUTES = 15;
    static final int CHALLENGE_TTL_SECONDS = 90;
    static final String GENESIS_HASH = "0".repeat(64);

    private final FlatTabAccountRepository accountRepository;
    private final PosTabChallengeRepository challengeRepository;
    private final PosOrderRepository orderRepository;
    private final PosDailyBatchRepository batchRepository;
    private final CommunityFlatRepository flatRepository;

    /** Offline orders older than this, or dated in the future beyond the skew, are refused. */
    static final int OFFLINE_MAX_AGE_DAYS = 7;
    static final int CLOCK_SKEW_MINUTES = 5;
    static final String HELD_FOR_REVIEW = "HELD_FOR_REVIEW";
    static final String VOIDED = "VOIDED";

    @org.springframework.beans.factory.annotation.Autowired
    public ClubhousePosService(FlatTabAccountRepository accountRepository, PosTabChallengeRepository challengeRepository,
                               PosOrderRepository orderRepository, PosDailyBatchRepository batchRepository,
                               CommunityFlatRepository flatRepository) {
        this.accountRepository = accountRepository;
        this.challengeRepository = challengeRepository;
        this.orderRepository = orderRepository;
        this.batchRepository = batchRepository;
        this.flatRepository = flatRepository;
    }

    @Transactional
    public FlatTabAccountDto getOrProvisionAccount(long societyId, long flatId, String unitCode) {
        FlatTabAccountEntity account = findOrCreateAccount(societyId, flatId, unitCode);
        return toAccountDto(account);
    }

    @Transactional(noRollbackFor = UnauthorizedActionException.class)
    public PosAuthorizationResponse authorizeOrder(PosOrderRequest req) {
        if (req.subtotalPaise() <= 0 || req.gstPaise() < 0) {
            throw new InvalidInputException("Order subtotal must be positive and GST non-negative");
        }
        String clientTxUuid = req.clientTxUuid() != null && !req.clientTxUuid().isBlank()
                ? req.clientTxUuid() : UUID.randomUUID().toString();

        // Idempotent replay guard
        Optional<PosOrderEntity> existing = orderRepository.findBySocietyIdAndClientTxUuid(req.societyId(), clientTxUuid);
        FlatTabAccountEntity account = findOrCreateAccount(req.societyId(), req.flatId(), req.unitCode());
        if (existing.isPresent()) {
            return new PosAuthorizationResponse("IDEMPOTENT_REPLAY", null, toOrderDto(existing.get()), toAccountDto(account));
        }

        long totalPaise = req.subtotalPaise() + req.gstPaise();
        String settlementMode = normalizeSettlementMode(req.settlementMode());
        if (!"PREPAID_WALLET".equals(settlementMode)) {
            if (account.isOverdueFrozen()) {
                throw new InvalidInputException("Flat tab is frozen due to overdue dues or offline overrun; settle via UPI/Wallet");
            }
            if (account.availableCreditPaise() < totalPaise) {
                throw new InvalidInputException("Insufficient flat tab credit headroom");
            }
        }

        String authMethod = req.authMethod() != null ? req.authMethod().trim().toUpperCase(Locale.ROOT) : "PUSH_CHALLENGE";
        if ("PIN".equals(authMethod)) {
            verifyResidentPinOrThrow(account, req.pin());
            PosOrderDto captured = captureOrderInternal(account, req, clientTxUuid, null, settlementMode, "PIN", false, false);
            return new PosAuthorizationResponse("CAPTURED", null, captured, toAccountDto(account));
        }
        if ("OFFLINE_QR".equals(authMethod)) {
            verifyOfflineTotpQrOrThrow(account, req.offlineTotpQr());
            PosOrderDto captured = captureOrderInternal(account, req, clientTxUuid, null, settlementMode, "OFFLINE_QR", false, false);
            return new PosAuthorizationResponse("CAPTURED", null, captured, toAccountDto(account));
        }

        // Push Confirmation: place atomic headroom hold for 90s while resident taps Approve
        if (!"PREPAID_WALLET".equals(settlementMode)) {
            account.setActiveHoldsPaise(account.getActiveHoldsPaise() + totalPaise);
            account.setUpdatedAt(Instant.now());
            accountRepository.save(account);
        }

        PosTabChallengeEntity challenge = new PosTabChallengeEntity();
        challenge.setChallengeId(UUID.randomUUID());
        challenge.setSocietyId(req.societyId());
        challenge.setFlatId(account.getFlatId());
        challenge.setUnitCode(account.getUnitCode());
        challenge.setTerminalId(req.terminalId());
        challenge.setOutletName(req.outletName());
        challenge.setClientTxUuid(clientTxUuid);
        challenge.setSubtotalPaise(req.subtotalPaise());
        challenge.setGstPaise(req.gstPaise());
        challenge.setTotalPaise(totalPaise);
        challenge.setItemsSummary(req.itemsSummary());
        challenge.setAuthMethod("PUSH_CHALLENGE");
        challenge.setStatus("PENDING");
        challenge.setExpiresAt(Instant.now().plus(CHALLENGE_TTL_SECONDS, ChronoUnit.SECONDS));
        challengeRepository.save(challenge);

        return new PosAuthorizationResponse("CHALLENGE_PENDING", toChallengeDto(challenge), null, toAccountDto(account));
    }

    @Transactional(readOnly = true)
    public FlatScope challengeScope(UUID challengeId) {
        PosTabChallengeEntity challenge = challengeRepository.findById(challengeId)
                .orElseThrow(() -> new ResourceNotFoundException("POS tab challenge not found: " + challengeId));
        return new FlatScope(challenge.getSocietyId(), challenge.getFlatId());
    }

    @Transactional
    public PosAuthorizationResponse resolvePushChallenge(UUID challengeId, ApproveChallengeRequest req) {
        PosTabChallengeEntity challenge = challengeRepository.findById(challengeId)
                .orElseThrow(() -> new ResourceNotFoundException("POS tab challenge not found: " + challengeId));
        if (!"PENDING".equals(challenge.getStatus())) {
            throw new InvalidInputException("Challenge already resolved: " + challenge.getStatus());
        }

        FlatTabAccountEntity account = findOrCreateAccount(
                challenge.getSocietyId(), challenge.getFlatId(), challenge.getUnitCode());
        long holdAmount = challenge.getTotalPaise();
        account.setActiveHoldsPaise(Math.max(0L, account.getActiveHoldsPaise() - holdAmount));
        account.setUpdatedAt(Instant.now());

        if (Instant.now().isAfter(challenge.getExpiresAt())) {
            challenge.setStatus("EXPIRED");
            challengeRepository.save(challenge);
            accountRepository.save(account);
            throw new InvalidInputException("Push confirmation expired after " + CHALLENGE_TTL_SECONDS + "s");
        }

        if (!req.approve()) {
            challenge.setStatus("DECLINED");
            challenge.setApprovedBy(req.approvedBy());
            challengeRepository.save(challenge);
            accountRepository.save(account);
            return new PosAuthorizationResponse("DECLINED", toChallengeDto(challenge), null, toAccountDto(account));
        }

        challenge.setStatus("APPROVED");
        challenge.setApprovedBy(req.approvedBy() != null ? req.approvedBy() : "RESIDENT_APP");
        challengeRepository.save(challenge);

        PosOrderRequest orderReq = new PosOrderRequest(
                challenge.getSocietyId(),
                challenge.getFlatId(),
                challenge.getUnitCode(),
                challenge.getTerminalId(),
                challenge.getOutletName(),
                challenge.getClientTxUuid(),
                challenge.getItemsSummary(),
                challenge.getSubtotalPaise(),
                challenge.getGstPaise(),
                account.getBillingPreference(),
                "PUSH_CHALLENGE",
                null,
                null
        );
        PosOrderDto captured = captureOrderInternal(
                account, orderReq, challenge.getClientTxUuid(), challenge.getChallengeId(),
                account.getBillingPreference(), "PUSH_CHALLENGE", false, false);
        return new PosAuthorizationResponse("CAPTURED", toChallengeDto(challenge), captured, toAccountDto(account));
    }

    /**
     * Applies a counter's offline queue. The counter took these orders without reaching the server, so nothing
     * the device says about the flat is trusted: each flat must be in this society, the unit label comes from
     * the society's own flat record, and amounts, dates and lengths are checked. Orders within the flat's
     * offline cap and credit are charged; larger ones, or ones on a frozen tab, are recorded as
     * HELD_FOR_REVIEW and charged only if an admin approves them. Refused orders are reported back.
     */
    @Transactional
    public OfflineSyncResultDto syncOfflineOrders(OfflineSyncBatchRequest batchReq) {
        List<PosOrderDto> syncedOrders = new ArrayList<>();
        List<OfflineSyncRejection> rejected = new ArrayList<>();
        int synced = 0;
        int deduped = 0;
        int held = 0;
        List<OfflineOrderSyncItem> items = batchReq.items() == null ? List.of() : batchReq.items();
        Set<String> seenInBatch = new HashSet<>();
        Instant now = Instant.now();

        for (OfflineOrderSyncItem item : items) {
            String problem = offlineItemProblem(item, now);
            if (problem == null && !seenInBatch.add(item.clientTxUuid())) {
                problem = "This order appears twice in the batch";
            }
            if (problem != null) {
                rejected.add(new OfflineSyncRejection(item == null ? null : item.clientTxUuid(), problem));
                continue;
            }
            Optional<PosOrderEntity> existing = orderRepository.findBySocietyIdAndClientTxUuid(
                    batchReq.societyId(), item.clientTxUuid());
            if (existing.isPresent()) {
                syncedOrders.add(toOrderDto(existing.get()));
                deduped++;
                continue;
            }
            Optional<CommunityFlat> flat = flatInSociety(batchReq.societyId(), item.flatId());
            if (flat.isEmpty()) {
                rejected.add(new OfflineSyncRejection(item.clientTxUuid(), "That flat is not in this society"));
                continue;
            }

            FlatTabAccountEntity account = findOrCreateAccount(batchReq.societyId(), item.flatId(), flatLabel(flat.get()));
            long total = item.subtotalPaise() + item.gstPaise();
            boolean overrun = account.isOverdueFrozen()
                    || account.availableCreditPaise() < total
                    || total > account.getOfflineFloorCapPaise();

            PosOrderRequest syntheticReq = new PosOrderRequest(
                    batchReq.societyId(),
                    account.getFlatId(),
                    account.getUnitCode(),
                    item.terminalId(),
                    item.outletName(),
                    item.clientTxUuid(),
                    item.itemsSummary(),
                    item.subtotalPaise(),
                    item.gstPaise(),
                    "FLAT_TAB",
                    item.authMethod() != null && !item.authMethod().isBlank() ? item.authMethod() : "OFFLINE_QR",
                    null,
                    null
            );
            if (overrun) {
                syncedOrders.add(recordOrder(account, syntheticReq, item.clientTxUuid(), null, "FLAT_TAB",
                        syntheticReq.authMethod(), true, true, item.orderedAt(), HELD_FOR_REVIEW));
                held++;
            } else {
                syncedOrders.add(captureOrderInternal(account, syntheticReq, item.clientTxUuid(), null,
                        "FLAT_TAB", syntheticReq.authMethod(), true, false, item.orderedAt()));
                synced++;
            }
        }

        return new OfflineSyncResultDto(items.size(), synced, deduped, held, syncedOrders, held, rejected);
    }

    /** Why an offline item can't be accepted as sent, or null if it can. */
    static String offlineItemProblem(OfflineOrderSyncItem item, Instant now) {
        if (item == null) return "Empty order";
        if (item.clientTxUuid() == null || item.clientTxUuid().isBlank() || item.clientTxUuid().length() > 100) {
            return "Missing or too long order id";
        }
        if (item.flatId() <= 0) return "Missing flat";
        if (item.subtotalPaise() < 0 || item.gstPaise() < 0 || item.subtotalPaise() + item.gstPaise() <= 0) {
            return "Amount must be more than zero";
        }
        if (item.terminalId() == null || item.terminalId().isBlank() || item.terminalId().length() > 60) {
            return "Missing or too long terminal id";
        }
        if (item.outletName() == null || item.outletName().isBlank() || item.outletName().length() > 120) {
            return "Missing or too long outlet name";
        }
        if (item.itemsSummary() == null || item.itemsSummary().isBlank() || item.itemsSummary().length() > 400) {
            return "Missing or too long item list";
        }
        if (item.authMethod() != null && item.authMethod().length() > 30) return "Unknown authorisation method";
        if (item.orderedAt() == null) return "Missing order time";
        if (item.orderedAt().isAfter(now.plus(CLOCK_SKEW_MINUTES, ChronoUnit.MINUTES))) {
            return "Order time is in the future";
        }
        if (item.orderedAt().isBefore(now.minus(OFFLINE_MAX_AGE_DAYS, ChronoUnit.DAYS))) {
            return "Order is older than " + OFFLINE_MAX_AGE_DAYS + " days";
        }
        return null;
    }

    /** Society of an order, for checking the caller's access before a review. */
    @Transactional(readOnly = true)
    public long orderSocietyId(UUID orderId) {
        return orderRepository.findById(orderId)
                .map(PosOrderEntity::getSocietyId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found"));
    }

    /**
     * An admin's decision on an offline order held for review. Approving charges it to the flat's tab now;
     * if that takes the flat over its credit, further tab charges are frozen until it is settled. Voiding
     * records the decision and charges nothing.
     */
    @Transactional
    public PosOrderDto reviewHeldOrder(UUID orderId, long societyId, ReviewHeldOrderRequest req, Long reviewerUserId) {
        PosOrderEntity order = orderRepository.findById(orderId)
                .filter(o -> o.getSocietyId() != null && o.getSocietyId() == societyId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found"));
        if (!HELD_FOR_REVIEW.equals(order.getStatus())) {
            throw new InvalidInputException("Only an order held for review can be approved or voided");
        }
        if (req.note() != null && req.note().length() > 500) {
            throw new InvalidInputException("Note is too long");
        }
        if (req.approve()) {
            FlatTabAccountEntity account = accountRepository.findBySocietyIdAndFlatId(societyId, order.getFlatId())
                    .orElseThrow(() -> new ResourceNotFoundException("Flat tab not found"));
            account.setUnbilledTabPaise(account.getUnbilledTabPaise() + order.getTotalPaise());
            if (account.availableCreditPaise() < 0) {
                account.setOverdueFrozen(true);
            }
            account.setUpdatedAt(Instant.now());
            accountRepository.save(account);
            order.setStatus("CAPTURED");
        } else {
            order.setStatus(VOIDED);
        }
        order.setReviewedBy(reviewerUserId);
        order.setReviewedAt(Instant.now());
        order.setReviewNote(req.note() == null || req.note().isBlank() ? null : req.note().trim());
        orderRepository.save(order);
        return toOrderDto(order);
    }

    @Transactional(readOnly = true)
    public OfflineTerminalSnapshotDto getOfflineTerminalSnapshot(long societyId) {
        List<FlatTabAccountEntity> accounts = accountRepository.findBySocietyIdOrderByUnitCodeAsc(societyId);
        List<OfflineSnapshotEntry> entries = accounts.stream()
                .map(a -> new OfflineSnapshotEntry(
                        a.getFlatId(),
                        a.getUnitCode(),
                        Math.max(0L, a.availableCreditPaise()),
                        a.getOfflineFloorCapPaise(),
                        a.isOverdueFrozen(),
                        a.getPinHash().substring(0, 16)
                ))
                .toList();
        String now = Instant.now().toString();
        String sig = ClubhouseCryptoUtil.hmacSha256Hex(societyId + ":" + now + ":" + entries.size());
        return new OfflineTerminalSnapshotDto(societyId, now, sig, entries);
    }

    @Transactional(readOnly = true)
    public List<PosOrderDto> listOrders(long societyId) {
        return orderRepository.findBySocietyIdOrderByOrderedAtDesc(societyId)
                .stream().map(this::toOrderDto).toList();
    }

    /** For the counter that sent it: has the resident answered yet? A lapsed request reads as EXPIRED. */
    @Transactional(readOnly = true)
    public PosTabChallengeDto getChallenge(UUID challengeId) {
        PosTabChallengeEntity challenge = challengeRepository.findById(challengeId)
                .orElseThrow(() -> new ResourceNotFoundException("POS tab challenge not found: " + challengeId));
        PosTabChallengeDto dto = toChallengeDto(challenge);
        if ("PENDING".equals(challenge.getStatus()) && challenge.getExpiresAt() != null
                && challenge.getExpiresAt().isBefore(Instant.now())) {
            return new PosTabChallengeDto(dto.challengeId(), dto.societyId(), dto.flatId(), dto.unitCode(),
                    dto.terminalId(), dto.outletName(), dto.subtotalPaise(), dto.gstPaise(), dto.totalPaise(),
                    dto.itemsSummary(), dto.authMethod(), "EXPIRED", dto.approvedBy(), dto.expiresAt(), dto.createdAt());
        }
        return dto;
    }

    /** A resident sets (or changes) their flat's 4-digit tab PIN; clears any lockout. */
    @Transactional
    public FlatTabAccountDto setTabPin(long societyId, long flatId, String pin) {
        if (pin == null || !pin.matches("\\d{4}")) {
            throw new InvalidInputException("The PIN must be exactly 4 digits");
        }
        if (pin.chars().distinct().count() == 1 || "1234".equals(pin) || "0123".equals(pin)) {
            throw new InvalidInputException("Choose a PIN that is harder to guess");
        }
        FlatTabAccountEntity account = findOrCreateAccount(societyId, flatId, null);
        account.setPinHash(ClubhouseCryptoUtil.hashPin(societyId, flatId, pin));
        account.setPinFailedAttempts(0);
        account.setPinLockedUntil(null);
        account.setUpdatedAt(Instant.now());
        return toAccountDto(accountRepository.save(account));
    }

    @Transactional(readOnly = true)
    public List<PosTabChallengeDto> listPendingChallenges(long societyId, long flatId) {
        return challengeRepository.findBySocietyIdAndFlatIdAndStatusOrderByCreatedAtDesc(societyId, flatId, "PENDING")
                .stream().map(this::toChallengeDto).toList();
    }

    @Transactional
    public PosDailyBatchDto closeAndReconcileDailyBatch(ReconcileBatchRequest req) {
        LocalDate date = req.businessDate() != null && !req.businessDate().isBlank()
                ? LocalDate.parse(req.businessDate())
                : LocalDate.now(IST);
        Instant start = date.atStartOfDay(IST).toInstant();
        Instant end = date.plusDays(1).atStartOfDay(IST).toInstant().minusNanos(1);

        List<PosOrderEntity> unbatched = orderRepository
                .findBySocietyIdAndTerminalIdAndBatchIdIsNullAndOrderedAtBetween(
                        req.societyId(), req.terminalId(), start, end);

        int nextSeq = batchRepository
                .findTopBySocietyIdAndTerminalIdAndBusinessDateOrderByBatchSeqDesc(req.societyId(), req.terminalId(), date)
                .map(b -> b.getBatchSeq() + 1)
                .orElse(1);

        long gross = 0L;
        long gst = 0L;
        long flatTab = 0L;
        long wallet = 0L;
        int overruns = 0;
        String hashRoot = GENESIS_HASH;

        UUID batchId = UUID.randomUUID();
        // Held and voided offline orders are not settled: held ones wait for an admin, voided ones were never charged.
        unbatched = unbatched.stream().filter(o -> "CAPTURED".equals(o.getStatus())).toList();
        for (PosOrderEntity order : unbatched) {
            gross += order.getTotalPaise();
            gst += order.getGstPaise();
            if ("PREPAID_WALLET".equals(order.getSettlementMode())) {
                wallet += order.getTotalPaise();
            } else {
                flatTab += order.getTotalPaise();
            }
            if (order.isOfflineOverrun()) {
                overruns++;
            }
            hashRoot = order.getHashChainDigest();
            order.setBatchId(batchId);
            order.setStatus("BATCH_SETTLED");
            orderRepository.save(order);
        }

        String erpStatus = overruns > 0 ? "RECON_WITH_OFFLINE_OVERRUN" : "MATCHED";
        String voucherRef = "JV-POS-" + date + "-" + req.terminalId() + "-B" + nextSeq;

        PosDailyBatchEntity batch = new PosDailyBatchEntity();
        batch.setBatchId(batchId);
        batch.setSocietyId(req.societyId());
        batch.setTerminalId(req.terminalId());
        batch.setBusinessDate(date);
        batch.setBatchSeq(nextSeq);
        batch.setOrderCount(unbatched.size());
        batch.setGrossPaise(gross);
        batch.setGstPaise(gst);
        batch.setFlatTabPaise(flatTab);
        batch.setWalletPaise(wallet);
        batch.setOfflineOverrunCount(overruns);
        batch.setHashChainRoot(hashRoot);
        batch.setErpStatus(erpStatus);
        batch.setErpVoucherRef(voucherRef);
        batch.setClosedAt(Instant.now());
        batchRepository.save(batch);

        return toBatchDto(batch);
    }

    @Transactional(readOnly = true)
    public List<PosDailyBatchDto> listBatches(long societyId) {
        return batchRepository.findBySocietyIdOrderByClosedAtDesc(societyId)
                .stream().map(this::toBatchDto).toList();
    }

    private PosOrderDto captureOrderInternal(
            FlatTabAccountEntity account,
            PosOrderRequest req,
            String clientTxUuid,
            UUID challengeId,
            String settlementMode,
            String authMethod,
            boolean provisionalOffline,
            boolean offlineOverrun) {
        return captureOrderInternal(
                account, req, clientTxUuid, challengeId, settlementMode,
                authMethod, provisionalOffline, offlineOverrun, Instant.now());
    }

    private PosOrderDto captureOrderInternal(
            FlatTabAccountEntity account,
            PosOrderRequest req,
            String clientTxUuid,
            UUID challengeId,
            String settlementMode,
            String authMethod,
            boolean provisionalOffline,
            boolean offlineOverrun,
            Instant orderedAt) {
        long totalPaise = req.subtotalPaise() + req.gstPaise();
        if (!"PREPAID_WALLET".equals(settlementMode)) {
            account.setUnbilledTabPaise(account.getUnbilledTabPaise() + totalPaise);
        }
        account.setUpdatedAt(Instant.now());
        accountRepository.save(account);
        return recordOrder(account, req, clientTxUuid, challengeId, settlementMode, authMethod,
                provisionalOffline, offlineOverrun, orderedAt, "CAPTURED");
    }

    /** Saves an order on the society's hash chain without touching the flat's tab. */
    private PosOrderDto recordOrder(
            FlatTabAccountEntity account,
            PosOrderRequest req,
            String clientTxUuid,
            UUID challengeId,
            String settlementMode,
            String authMethod,
            boolean provisionalOffline,
            boolean offlineOverrun,
            Instant orderedAt,
            String status) {
        long totalPaise = req.subtotalPaise() + req.gstPaise();

        String prevHash = orderRepository.findTopBySocietyIdOrderByCreatedAtDesc(req.societyId())
                .map(PosOrderEntity::getHashChainDigest)
                .orElse(GENESIS_HASH);
        String digest = ClubhouseCryptoUtil.sha256Hex(prevHash + "|" + clientTxUuid + "|" + totalPaise + "|" + account.getFlatId());

        PosOrderEntity order = new PosOrderEntity();
        order.setOrderId(UUID.randomUUID());
        order.setSocietyId(req.societyId());
        order.setFlatId(account.getFlatId());
        order.setUnitCode(account.getUnitCode());
        order.setTerminalId(req.terminalId());
        order.setOutletName(req.outletName());
        order.setClientTxUuid(clientTxUuid);
        order.setChallengeId(challengeId);
        order.setItemsSummary(req.itemsSummary());
        order.setSubtotalPaise(req.subtotalPaise());
        order.setGstPaise(req.gstPaise());
        order.setTotalPaise(totalPaise);
        order.setSettlementMode(settlementMode);
        order.setAuthMethod(authMethod);
        order.setStatus(status);
        order.setProvisionalOffline(provisionalOffline);
        order.setOfflineOverrun(offlineOverrun);
        order.setPrevOrderHash(prevHash);
        order.setHashChainDigest(digest);
        order.setOrderedAt(orderedAt != null ? orderedAt : Instant.now());
        orderRepository.save(order);
        return toOrderDto(order);
    }

    private void verifyResidentPinOrThrow(FlatTabAccountEntity account, String pin) {
        Instant now = Instant.now();
        if (account.getPinLockedUntil() != null && account.getPinLockedUntil().isAfter(now)) {
            throw new UnauthorizedActionException("Flat tab PIN is locked until " + account.getPinLockedUntil());
        }
        if (account.getPinHash() == null) {
            throw new InvalidInputException(
                    "This flat has not set a clubhouse PIN. Send the charge to the resident's phone instead.");
        }
        if (pin == null || !pin.matches("\\d{4}")) {
            throw new InvalidInputException("Resident PIN must be exactly 4 digits");
        }
        String candidateHash = ClubhouseCryptoUtil.hashPin(account.getSocietyId(), account.getFlatId(), pin);
        if (!ClubhouseCryptoUtil.constantTimeEquals(account.getPinHash(), candidateHash)) {
            int nextFails = account.getPinFailedAttempts() + 1;
            account.setPinFailedAttempts(nextFails);
            if (nextFails >= MAX_PIN_ATTEMPTS) {
                account.setPinLockedUntil(now.plus(PIN_LOCK_MINUTES, ChronoUnit.MINUTES));
            }
            account.setUpdatedAt(now);
            accountRepository.save(account);
            throw new UnauthorizedActionException("Invalid resident PIN (attempt " + nextFails + " of " + MAX_PIN_ATTEMPTS + ")");
        }
        account.setPinFailedAttempts(0);
        account.setPinLockedUntil(null);
        accountRepository.save(account);
    }

    private void verifyOfflineTotpQrOrThrow(FlatTabAccountEntity account, String offlineQr) {
        if (offlineQr == null || !offlineQr.startsWith("MANA-POS-QR:")) {
            throw new UnauthorizedActionException("Invalid offline dynamic PIN QR payload");
        }
        String[] parts = offlineQr.split(":");
        if (parts.length < 4) {
            throw new UnauthorizedActionException("Malformed offline dynamic PIN QR");
        }
        long qrFlatId = Long.parseLong(parts[1]);
        if (qrFlatId != account.getFlatId()) {
            throw new UnauthorizedActionException("Offline QR flat mismatch");
        }
        long slotVal;
        try {
            slotVal = Long.parseLong(parts[2]);
        } catch (NumberFormatException e) {
            throw new UnauthorizedActionException("Malformed offline dynamic PIN QR timestamp");
        }
        long nowSec = Instant.now().getEpochSecond();
        long qrEpochSec = (slotVal > 1_000_000_000_000L) ? (slotVal / 1000L)
                : (slotVal > 1_000_000_000L ? slotVal : slotVal * 30L);
        if (Math.abs(nowSec - qrEpochSec) > 120L) {
            throw new UnauthorizedActionException("Offline dynamic PIN QR has expired");
        }
        String expectedSig = ClubhouseCryptoUtil.hmacSha256Hex(parts[1] + ":" + parts[2]).substring(0, 12);
        if (!ClubhouseCryptoUtil.constantTimeEquals(expectedSig, parts[3])) {
            throw new UnauthorizedActionException("Offline dynamic PIN QR signature check failed");
        }
    }

    /**
     * The flat's tab, created on first use. The unit label is the society's own flat record when there is
     * one; a label sent by a device is used only for a flat the server has no record of (legacy data).
     */
    private Optional<CommunityFlat> flatInSociety(long societyId, long flatId) {
        if (flatRepository == null) return Optional.empty();
        return flatRepository.findById(flatId)
                .filter(f -> f.getCommunity() != null && f.getCommunity().getId() != null
                        && f.getCommunity().getId() == societyId);
    }

    /** "B - 204" from the society's flat record, at most 40 characters (the column size). */
    static String flatLabel(CommunityFlat flat) {
        String tower = flat.getTowerBlock() == null ? "" : flat.getTowerBlock().trim();
        String number = flat.getFlatNumber() == null ? "" : flat.getFlatNumber().trim();
        String label = tower.isEmpty() ? number : number.isEmpty() ? tower : tower + " - " + number;
        return truncate(label.isEmpty() ? "Flat " + flat.getId() : label, 40);
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }

    private FlatTabAccountEntity findOrCreateAccount(long societyId, long flatId, String unitCode) {
        String serverLabel = flatInSociety(societyId, flatId).map(ClubhousePosService::flatLabel).orElse(null);
        Optional<FlatTabAccountEntity> found = accountRepository.findBySocietyIdAndFlatId(societyId, flatId);
        if (found.isPresent()) {
            FlatTabAccountEntity acc = found.get();
            if (serverLabel != null && !serverLabel.equals(acc.getUnitCode())) {
                acc.setUnitCode(serverLabel);
                accountRepository.save(acc);
            }
            return acc;
        }
        String label = serverLabel != null ? serverLabel : unitCode;
        FlatTabAccountEntity acc = new FlatTabAccountEntity();
        acc.setAccountId(UUID.randomUUID());
        acc.setSocietyId(societyId);
        acc.setFlatId(flatId);
        acc.setUnitCode(label != null && !label.isBlank() ? truncate(label, 40) : "Flat " + flatId);
        acc.setCreditLimitPaise(1_000_000L);
        acc.setOfflineFloorCapPaise(150_000L);
        return accountRepository.save(acc);
    }

    private static String normalizeSettlementMode(String mode) {
        if (mode == null || mode.isBlank()) return "FLAT_TAB";
        return mode.trim().toUpperCase(Locale.ROOT);
    }

    private FlatTabAccountDto toAccountDto(FlatTabAccountEntity a) {
        return new FlatTabAccountDto(
                a.getAccountId(), a.getSocietyId(), a.getFlatId(), a.getUnitCode(),
                a.getCreditLimitPaise(), a.getUnbilledTabPaise(), a.getActiveHoldsPaise(),
                a.availableCreditPaise(), a.getOfflineFloorCapPaise(), a.getBillingPreference(),
                a.isOverdueFrozen(), a.getPinFailedAttempts(), a.getPinLockedUntil(),
                a.getPinHash() != null
        );
    }

    private PosTabChallengeDto toChallengeDto(PosTabChallengeEntity c) {
        return new PosTabChallengeDto(
                c.getChallengeId(), c.getSocietyId(), c.getFlatId(), c.getUnitCode(),
                c.getTerminalId(), c.getOutletName(), c.getSubtotalPaise(), c.getGstPaise(),
                c.getTotalPaise(), c.getItemsSummary(), c.getAuthMethod(), c.getStatus(),
                c.getApprovedBy(), c.getExpiresAt(), c.getCreatedAt()
        );
    }

    private PosOrderDto toOrderDto(PosOrderEntity o) {
        return new PosOrderDto(
                o.getOrderId(), o.getSocietyId(), o.getFlatId(), o.getUnitCode(),
                o.getTerminalId(), o.getOutletName(), o.getClientTxUuid(), o.getItemsSummary(),
                o.getSubtotalPaise(), o.getGstPaise(), o.getTotalPaise(), o.getSettlementMode(),
                o.getAuthMethod(), o.getStatus(), o.isProvisionalOffline(), o.isOfflineOverrun(),
                o.getHashChainDigest(), o.getBatchId(), o.getOrderedAt()
        );
    }

    private PosDailyBatchDto toBatchDto(PosDailyBatchEntity b) {
        return new PosDailyBatchDto(
                b.getBatchId(), b.getSocietyId(), b.getTerminalId(), b.getBusinessDate().toString(),
                b.getBatchSeq(), b.getOrderCount(), b.getGrossPaise(), b.getGstPaise(),
                b.getFlatTabPaise(), b.getWalletPaise(), b.getOfflineOverrunCount(),
                b.getHashChainRoot(), b.getErpStatus(), b.getErpVoucherRef(), b.getClosedAt()
        );
    }
}
