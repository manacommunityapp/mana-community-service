package com.manacommunity.api.dev;

import com.manacommunity.api.cfbos.wallet.engine.WalletEngine;
import com.manacommunity.api.cfbos.wallet.entity.CfbosWalletTransaction;
import com.manacommunity.api.cfbos.wallet.enums.WalletTransactionType;
import com.manacommunity.api.education.service.EducationCampusService;
import com.manacommunity.api.fresh.city.dto.CityDto;
import com.manacommunity.api.fresh.city.service.FreshCityService;
import com.manacommunity.api.healthguard.dto.HealthDataConsentRequest;
import com.manacommunity.api.healthguard.dto.HealthObservationBatchRequest;
import com.manacommunity.api.healthguard.provider.HealthProviderCatalog;
import com.manacommunity.api.healthguard.service.HealthDataService;
import com.manacommunity.api.model.BillingRun;
import com.manacommunity.api.model.BillingRunLineItem;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.model.Invoice;
import com.manacommunity.api.parking.anpr.dto.AnprWebhookPayload;
import com.manacommunity.api.parking.anpr.dto.AnprWebhookResponse;
import com.manacommunity.api.parking.anpr.service.AnprGateService;
import com.manacommunity.api.payment.entity.BankMandate;
import com.manacommunity.api.payment.repository.BankMandateRepository;
import com.manacommunity.api.payments.entity.PaymentOrder;
import com.manacommunity.api.payments.model.PaymentOrderStatus;
import com.manacommunity.api.payments.repository.PaymentOrderRepository;
import com.manacommunity.api.payments.service.UnifiedPaymentOrderService;
import com.manacommunity.api.repository.BillingRunLineItemRepository;
import com.manacommunity.api.repository.BillingRunRepository;
import com.manacommunity.api.repository.InvoiceRepository;
import com.manacommunity.api.security.HeldFeatureGuard;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.lang.Nullable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Non-production end-to-end QA harness enabling wallet top-ups, simulated gateway captures,
 * itemized sample maintenance invoices, bank mandate activation, ANPR/SmartDevice/Wearable/School
 * hardware simulations, and Fresh test city seeding on {@code dev}/{@code local} profiles when
 * external partner/hardware credentials are not yet provisioned. Never loaded in {@code prod}.
 */
@Slf4j
@Profile({"dev", "local"})
@RestController
@RequestMapping("/api/dev/simulator")
@PreAuthorize("isAuthenticated()")
public class DevE2eSimulatorController {

    private static final BigDecimal MAX_DEV_TOPUP = new BigDecimal("100000.00");

    private final WalletEngine walletEngine;
    private final UnifiedPaymentOrderService paymentOrderService;
    private final PaymentOrderRepository paymentOrderRepository;
    private final AppUserRepository userRepository;
    private final BillingRunRepository billingRunRepository;
    private final InvoiceRepository invoiceRepository;
    private final BillingRunLineItemRepository lineItemRepository;
    @Nullable private final Environment environment;
    @Nullable private final BankMandateRepository bankMandateRepository;
    @Nullable private final AnprGateService anprGateService;
    @Nullable private final HealthDataService healthDataService;
    @Nullable private final FreshCityService freshCityService;
    @Nullable private final EducationCampusService educationCampusService;

    DevE2eSimulatorController(
            WalletEngine walletEngine,
            UnifiedPaymentOrderService paymentOrderService,
            PaymentOrderRepository paymentOrderRepository,
            AppUserRepository userRepository,
            BillingRunRepository billingRunRepository,
            InvoiceRepository invoiceRepository,
            BillingRunLineItemRepository lineItemRepository) {
        this(walletEngine, paymentOrderService, paymentOrderRepository, userRepository,
                billingRunRepository, invoiceRepository, lineItemRepository,
                null, null, null, null, null, null);
    }

    @Autowired
    DevE2eSimulatorController(
            WalletEngine walletEngine,
            UnifiedPaymentOrderService paymentOrderService,
            PaymentOrderRepository paymentOrderRepository,
            AppUserRepository userRepository,
            BillingRunRepository billingRunRepository,
            InvoiceRepository invoiceRepository,
            BillingRunLineItemRepository lineItemRepository,
            @Nullable Environment environment,
            @Nullable BankMandateRepository bankMandateRepository,
            @Nullable AnprGateService anprGateService,
            @Nullable HealthDataService healthDataService,
            @Nullable FreshCityService freshCityService,
            @Nullable EducationCampusService educationCampusService) {
        this.walletEngine = walletEngine;
        this.paymentOrderService = paymentOrderService;
        this.paymentOrderRepository = paymentOrderRepository;
        this.userRepository = userRepository;
        this.billingRunRepository = billingRunRepository;
        this.invoiceRepository = invoiceRepository;
        this.lineItemRepository = lineItemRepository;
        this.environment = environment;
        this.bankMandateRepository = bankMandateRepository;
        this.anprGateService = anprGateService;
        this.healthDataService = healthDataService;
        this.freshCityService = freshCityService;
        this.educationCampusService = educationCampusService;
    }

    @GetMapping("/status")
    public ResponseEntity<Map<String, Object>> status() {
        Map<String, Object> switches = new LinkedHashMap<>();
        switches.put("kittyLedgerEnabled", readBool(HeldFeatureGuard.KITTY_LEDGER, false));
        switches.put("bankMandatesEnabled", readBool(HeldFeatureGuard.BANK_MANDATES, false));
        switches.put("freshNewCityEnabled", readBool(HeldFeatureGuard.FRESH_NEW_CITY, false));
        switches.put("gatewayRefundsEnabled", readBool("app.launch.gateway-refunds-enabled", true));
        switches.put("bbpsEnabled", readBool("app.bbps.enabled", false));
        switches.put("rechargeEnabled", readBool("app.recharge.enabled", false));

        return ResponseEntity.ok(Map.of(
                "active", true,
                "mode", "DEV_SIMULATOR",
                "launchSwitches", switches,
                "capabilities", List.of(
                        "wallet_topup",
                        "order_settle",
                        "sample_invoice",
                        "bank_mandate_activate",
                        "anpr_plate_event",
                        "wearables_sync",
                        "education_campus_device_punch",
                        "fresh_seed_test_city",
                        "smart_device_sandbox"
                )
        ));
    }

    @PostMapping("/wallet/topup")
    @Transactional
    public ResponseEntity<Map<String, Object>> topUpWallet(
            @RequestBody(required = false) WalletTopupRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        if (principal == null || principal.getId() == null) {
            throw new AccessDeniedException("Authentication required.");
        }
        BigDecimal amount = (req != null && req.amount() != null)
                ? req.amount() : new BigDecimal("5000.00");
        if (amount.compareTo(BigDecimal.ZERO) <= 0 || amount.compareTo(MAX_DEV_TOPUP) > 0) {
            throw new IllegalArgumentException("Simulated top-up must be between 0.01 and " + MAX_DEV_TOPUP);
        }

        Long targetUserId = (req != null && req.residentUserId() != null)
                ? req.residentUserId() : principal.getId();
        if (!targetUserId.equals(principal.getId())) {
            if (!isSocietyOrPlatformAdmin(principal)) {
                throw new AccessDeniedException("Only admins can credit another user's dev wallet.");
            }
            AppUser target = userRepository.findById(targetUserId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Target user not found"));
            requireSameCommunityUnlessSuperAdmin(principal, target.getCommunity());
        }

        String narration = (req != null && req.note() != null && !req.note().isBlank())
                ? req.note().trim() : "Dev E2E simulator wallet credit";
        CfbosWalletTransaction txn = walletEngine.creditWallet(
                targetUserId, amount, WalletTransactionType.TOPUP, "DEV_SIMULATOR", 0L, narration);

        log.info("[DEV-SIM] Credited wallet userId={} amount={} balanceAfter={} byUser={}",
                targetUserId, amount, txn.getBalanceAfter(), principal.getId());

        return ResponseEntity.ok(Map.of(
                "userId", targetUserId,
                "amount", amount,
                "balanceAfter", txn.getBalanceAfter(),
                "transactionId", txn.getId()
        ));
    }

    @PostMapping("/orders/{orderId}/settle")
    @Transactional
    public ResponseEntity<Map<String, Object>> settleOrder(
            @PathVariable Long orderId,
            @RequestBody(required = false) SettleOrderRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        if (principal == null || principal.getId() == null) {
            throw new AccessDeniedException("Authentication required.");
        }
        PaymentOrder order = paymentOrderRepository.findById(orderId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "PaymentOrder not found"));

        boolean isOwner = order.getPayerUserId() != null && order.getPayerUserId().equals(principal.getId());
        boolean isAdmin = isSocietyOrPlatformAdmin(principal)
                && (hasSuperAdminRole(principal)
                || (principal.getCommunityId() != null && principal.getCommunityId().equals(order.getCommunityId())));
        if (!isOwner && !isAdmin) {
            throw new AccessDeniedException("You cannot settle another user's payment order.");
        }

        if (order.getStatus() != PaymentOrderStatus.INITIATED
                && order.getStatus() != PaymentOrderStatus.PENDING
                && order.getStatus() != PaymentOrderStatus.EXPIRED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Order #" + orderId + " is already in terminal/post-capture state: " + order.getStatus());
        }

        String outcome = (req != null && req.outcome() != null) ? req.outcome().trim().toUpperCase() : "SUCCESS";
        if (order.getStatus() == PaymentOrderStatus.INITIATED) {
            String gwOrderId = order.getGatewayOrderId() != null ? order.getGatewayOrderId() : "DEV-GW-" + order.getId();
            order = paymentOrderService.bindGatewayOrder(order.getId(), order.getGateway(), gwOrderId);
        }

        PaymentOrder settled;
        if ("FAILED".equals(outcome)) {
            String reason = (req != null && req.failureReason() != null && !req.failureReason().isBlank())
                    ? req.failureReason().trim() : "Simulated failure via dev harness";
            settled = paymentOrderService.markFailed(order.getIdempotencyKey(), reason);
        } else if ("SUCCESS".equals(outcome)) {
            String gwPayId = "DEV-PAY-" + order.getId() + "-" + UUID.randomUUID().toString().substring(0, 6);
            String gwOrderId = order.getGatewayOrderId() != null ? order.getGatewayOrderId() : "DEV-GW-" + order.getId();
            settled = paymentOrderService.markSuccess(order.getIdempotencyKey(), gwPayId, gwOrderId);
        } else {
            throw new IllegalArgumentException("Unsupported outcome: " + outcome + " (expected SUCCESS or FAILED)");
        }

        log.info("[DEV-SIM] Settled orderId={} outcome={} status={} byUser={}",
                orderId, outcome, settled.getStatus(), principal.getId());

        return ResponseEntity.ok(Map.of(
                "orderId", settled.getId(),
                "status", settled.getStatus().name(),
                "referenceType", settled.getReferenceType() != null ? settled.getReferenceType().name() : "",
                "referenceId", settled.getReferenceId() != null ? settled.getReferenceId() : 0L,
                "amount", settled.getAmount()
        ));
    }

    @PostMapping("/invoices/sample")
    @Transactional
    public ResponseEntity<Map<String, Object>> createSampleMaintenanceInvoice(
            @RequestBody(required = false) SampleInvoiceRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        if (principal == null || principal.getId() == null) {
            throw new AccessDeniedException("Authentication required.");
        }
        Long targetUserId = (req != null && req.residentUserId() != null)
                ? req.residentUserId() : principal.getId();
        if (!targetUserId.equals(principal.getId()) && !isSocietyOrPlatformAdmin(principal)) {
            throw new AccessDeniedException("Only admins can generate invoices for another user.");
        }

        AppUser resident = userRepository.findById(targetUserId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
        Community community = resident.getCommunity();
        if (community == null) {
            throw new IllegalStateException("Resident must belong to a community to receive a sample invoice.");
        }
        if (!targetUserId.equals(principal.getId())) {
            requireSameCommunityUnlessSuperAdmin(principal, community);
        }

        InvoiceBundle bundle = buildAndSaveSampleInvoice(
                resident, community, req,
                billingRunRepository, invoiceRepository, lineItemRepository);

        return ResponseEntity.ok(Map.of(
                "invoiceId", bundle.invoice().getId(),
                "invoiceNumber", bundle.invoice().getInvoiceNumber(),
                "totalAmount", bundle.invoice().getTotalAmount(),
                "status", bundle.invoice().getStatus(),
                "lineItemId", bundle.lineItem().getId()
        ));
    }

    /** #28 Temporary Dev auto-debit bank mandate activation (bypasses external e-NACH callback). */
    @PostMapping("/bank-mandates/{mandateId}/activate")
    @Transactional
    public ResponseEntity<Map<String, Object>> activateBankMandate(
            @PathVariable Long mandateId,
            @AuthenticationPrincipal UserPrincipal principal) {
        if (principal == null || principal.getId() == null) {
            throw new AccessDeniedException("Authentication required.");
        }
        if (bankMandateRepository == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Bank mandate repository unavailable");
        }
        BankMandate mandate = bankMandateRepository.findById(mandateId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "BankMandate not found"));

        boolean isOwner = mandate.getUser() != null && principal.getId().equals(mandate.getUser().getId());
        if (!isOwner) {
            if (!isSocietyOrPlatformAdmin(principal)) {
                throw new AccessDeniedException("Only owners or society admins can activate this mandate.");
            }
            requireSameCommunityUnlessSuperAdmin(principal, mandate.getCommunity());
        }
        mandate.setStatus("ACTIVE");
        BankMandate saved = bankMandateRepository.save(mandate);
        log.info("[DEV-SIM] Activated bank mandate id={} ref={} byUser={}", saved.getId(), saved.getMandateRef(), principal.getId());
        return ResponseEntity.ok(Map.of(
                "mandateId", saved.getId(),
                "mandateRef", saved.getMandateRef() != null ? saved.getMandateRef() : "",
                "status", saved.getStatus()
        ));
    }

    /** #13 Temporary Dev ANPR camera plate simulation (calls real AnprGateService without hardware box). */
    @PostMapping("/anpr/plate-event")
    @Transactional
    public ResponseEntity<AnprWebhookResponse> simulateAnprPlateEvent(
            @RequestBody AnprSimulationRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        if (principal == null || principal.getId() == null) {
            throw new AccessDeniedException("Authentication required.");
        }
        if (!isSecurityOrAdmin(principal)) {
            throw new AccessDeniedException("Only guards or society admins can simulate ANPR gate scans.");
        }
        if (anprGateService == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "ANPR service unavailable");
        }
        Long communityId = req != null && req.communityId() != null ? req.communityId() : principal.getCommunityId();
        if (communityId == null) {
            throw new IllegalArgumentException("communityId is required for ANPR simulation.");
        }
        if (!hasSuperAdminRole(principal) && !communityId.equals(principal.getCommunityId())) {
            throw new AccessDeniedException("Cross-community ANPR simulation denied.");
        }
        String plate = req != null && req.plateNumber() != null && !req.plateNumber().isBlank()
                ? req.plateNumber().trim().toUpperCase(Locale.ROOT)
                : "TS09DEV001";
        String gateId = req != null && req.gateId() != null && !req.gateId().isBlank()
                ? req.gateId().trim() : "GATE_MAIN_IN";
        String direction = req != null && req.direction() != null && !req.direction().isBlank()
                ? req.direction().trim().toUpperCase(Locale.ROOT) : "ENTRY";
        AnprWebhookPayload payload = new AnprWebhookPayload(
                System.currentTimeMillis(),
                gateId,
                direction,
                plate,
                req != null && req.confidence() != null ? req.confidence() : 0.99,
                "RECOGNISED",
                OffsetDateTime.now().toString(),
                "DEV_SIMULATOR"
        );
        return ResponseEntity.ok(anprGateService.processWebhook(communityId, payload));
    }

    /** #45 Temporary Dev wearable sync simulation (submits observations without Fitbit/Google Fit OAuth). */
    @PostMapping("/wearables/sync")
    @Transactional
    public ResponseEntity<Map<String, Object>> simulateWearableSync(
            @RequestBody(required = false) WearableSimulationRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        if (principal == null || principal.getId() == null) {
            throw new AccessDeniedException("Authentication required.");
        }
        if (healthDataService == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "HealthDataService unavailable");
        }
        Long targetUserId = (req != null && req.residentUserId() != null)
                ? req.residentUserId() : principal.getId();
        if (!targetUserId.equals(principal.getId())) {
            if (!isSocietyOrPlatformAdmin(principal)) {
                throw new AccessDeniedException("Only admins can simulate wearable sync for another user.");
            }
            AppUser target = userRepository.findById(targetUserId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Target user not found"));
            requireSameCommunityUnlessSuperAdmin(principal, target.getCommunity());
        }

        String provider = (req != null && req.provider() != null && !req.provider().isBlank())
                ? req.provider().trim().toUpperCase(Locale.ROOT) : "FITBIT";
        String type = (req != null && req.metricType() != null && !req.metricType().isBlank())
                ? req.metricType().trim().toUpperCase(Locale.ROOT) : "HEART_RATE";
        BigDecimal value = (req != null && req.value() != null) ? req.value() : new BigDecimal("76");
        OffsetDateTime end = OffsetDateTime.now();
        OffsetDateTime start = end.minusMinutes(5);

        HealthObservationBatchRequest.Observation obs = new HealthObservationBatchRequest.Observation();
        obs.setSourceRecordId("dev-sim-" + UUID.randomUUID().toString().substring(0, 8));
        obs.setType(type);
        obs.setSourceApp("dev-simulator-" + provider.toLowerCase(Locale.ROOT));
        obs.setNumericValue(value);
        obs.setUnit(req != null && req.unit() != null ? req.unit() : ("HEART_RATE".equals(type) ? "bpm" : "SPO2".equals(type) ? "%" : "count"));
        obs.setStartedAt(start);
        obs.setEndedAt(end);

        HealthObservationBatchRequest batch = new HealthObservationBatchRequest();
        batch.setProvider(provider);
        batch.setObservations(List.of(obs));

        String requiredScope = HealthProviderCatalog.scopeForObservationType(type);
        var activeScopes = healthDataService.getConsents(targetUserId).stream()
                .filter(c -> provider.equalsIgnoreCase(c.provider()) && c.revokedAt() == null)
                .map(com.manacommunity.api.healthguard.dto.HealthDataConsentDto::scope)
                .collect(java.util.stream.Collectors.toCollection(java.util.LinkedHashSet<String>::new));
        if (!activeScopes.contains(requiredScope)) {
            activeScopes.add(requiredScope);
            HealthDataConsentRequest consentReq = new HealthDataConsentRequest();
            consentReq.setProvider(provider);
            consentReq.setConsentVersion("dev-sim-v1");
            consentReq.setGrantedScopes(List.copyOf(activeScopes));
            healthDataService.saveConsents(targetUserId, consentReq);
        }

        int persisted = healthDataService.saveObservations(targetUserId, batch);
        return ResponseEntity.ok(Map.of(
                "userId", targetUserId,
                "provider", provider,
                "metricType", type,
                "value", value,
                "ingestedCount", persisted
        ));
    }

    /** #42 Temporary Dev school RFID/biometric device punch simulation. */
    @PostMapping("/education/campus-device-punch")
    @Transactional
    public ResponseEntity<Map<String, Object>> simulateEducationCampusPunch(
            @RequestBody CampusDevicePunchRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        if (principal == null || principal.getId() == null) {
            throw new AccessDeniedException("Authentication required.");
        }
        if (educationCampusService == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "EducationCampusService unavailable");
        }
        if (req == null || req.institutionId() == null || req.branchId() == null || req.studentId() == null) {
            throw new IllegalArgumentException("institutionId, branchId, and studentId are required.");
        }
        String method = (req.method() != null && !req.method().isBlank())
                ? req.method().trim().toUpperCase(Locale.ROOT) : "RFID";
        String eventType = (req.eventType() != null && !req.eventType().isBlank())
                ? req.eventType().trim().toUpperCase(Locale.ROOT) : "IN";
        String token = UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
        String deviceCode = "DEV-SIM-" + method + "-" + token;
        String credential = "DEV-CARD-" + req.studentId() + "-" + token;

        Map<String, Object> device = educationCampusService.registerDevice(
                principal, req.institutionId(), Map.of(
                        "branchId", req.branchId(),
                        "deviceCode", deviceCode,
                        "integrationType", method
                ));
        educationCampusService.registerCredential(
                principal, req.institutionId(), req.studentId(), Map.of(
                        "method", method,
                        "credential", credential
                ));
        Map<String, Object> savedEvent = educationCampusService.ingestDeviceEvent(
                req.institutionId(),
                deviceCode,
                String.valueOf(device.get("deviceSecret")),
                Map.of(
                        "method", method,
                        "credential", credential,
                        "eventReference", "DEV-EVT-" + token,
                        "eventType", eventType,
                        "occurredAt", OffsetDateTime.now().toString()
                ));
        return ResponseEntity.status(HttpStatus.CREATED).body(savedEvent);
    }

    /** #34 / #35 Idempotent Dev Fresh city + Chanda Nagar diet pilot zone seeder. */
    @PostMapping("/fresh/seed-test-city")
    @Transactional
    public ResponseEntity<CityDto> seedFreshTestCity(
            @RequestBody(required = false) SeedFreshCityRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        if (!isSocietyOrPlatformAdmin(principal)) {
            throw new AccessDeniedException("Only admins can seed Fresh Dev pilot cities.");
        }
        if (freshCityService == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "FreshCityService unavailable");
        }
        String code = (req != null && req.code() != null && !req.code().isBlank())
                ? req.code().trim().toUpperCase(Locale.ROOT) : "CHANDA_NAGAR_DEV";
        return freshCityService.getAllActiveCities().stream()
                .filter(c -> code.equalsIgnoreCase(c.getCode()))
                .findFirst()
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.status(HttpStatus.CREATED).body(freshCityService.launchNewCity(
                        code,
                        (req != null && req.name() != null && !req.name().isBlank()) ? req.name() : "Chanda Nagar (Dev Pilot)",
                        (req != null && req.state() != null && !req.state().isBlank()) ? req.state() : "Telangana",
                        "06:00-23:00",
                        LocalTime.of(22, 0),
                        "WALLET,UPI,CARD,COD",
                        "Chanda Nagar Central Zone",
                        code + "_Z1",
                        null,
                        "Chanda Nagar Sector 1",
                        "Chanda Nagar Dev Diet & Fresh Hub"
                )));
    }

    static InvoiceBundle buildAndSaveSampleInvoice(
            AppUser resident,
            Community community,
            SampleInvoiceRequest req,
            BillingRunRepository billingRunRepository,
            InvoiceRepository invoiceRepository,
            BillingRunLineItemRepository lineItemRepository) {
        BigDecimal maint = positiveOrDefault(req != null ? req.maintenanceAmount() : null, new BigDecimal("2500.00"));
        BigDecimal sinking = positiveOrDefault(req != null ? req.sinkingFund() : null, new BigDecimal("500.00"));
        BigDecimal water = positiveOrDefault(req != null ? req.waterCharges() : null, new BigDecimal("400.00"));
        BigDecimal parking = positiveOrDefault(req != null ? req.parkingCharges() : null, new BigDecimal("300.00"));
        BigDecimal total = maint.add(sinking).add(water).add(parking);

        LocalDate today = LocalDate.now();
        BillingRun run = billingRunRepository
                .findByCommunityIdAndBillingMonthAndBillingYearAndRunType(
                        community.getId(), today.getMonthValue(), today.getYear(), "MAINTENANCE")
                .orElseGet(() -> billingRunRepository.save(BillingRun.builder()
                        .idempotencyKey("DEV-RUN-" + community.getId() + "-" + today.getYear() + "-" + today.getMonthValue())
                        .community(community)
                        .billingMonth(today.getMonthValue())
                        .billingYear(today.getYear())
                        .runType("MAINTENANCE")
                        .status("COMPLETED")
                        .totalFlats(1)
                        .processedFlats(1)
                        .totalAmount(total)
                        .gstAmount(BigDecimal.ZERO)
                        .startedAt(LocalDateTime.now())
                        .completedAt(LocalDateTime.now())
                        .build()));

        String suffix = UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        Invoice invoice = invoiceRepository.save(Invoice.builder()
                .invoiceNumber("INV-DEV-" + today.getYear() + "-" + suffix)
                .resident(resident)
                .community(community)
                .taxableAmount(total)
                .cgst(BigDecimal.ZERO)
                .sgst(BigDecimal.ZERO)
                .totalAmount(total)
                .dueDate(today.plusDays(15))
                .status("UNPAID")
                .build());

        String flatLabel = (resident.getFlatNo() != null && !resident.getFlatNo().isBlank())
                ? resident.getFlatNo() : ("DEV-" + resident.getId());
        BillingRunLineItem item = lineItemRepository.save(BillingRunLineItem.builder()
                .billingRun(run)
                .resident(resident)
                .flatNo(flatLabel)
                .maintenanceAmount(maint)
                .sinkingFund(sinking)
                .waterCharges(water)
                .parkingCharges(parking)
                .discountAmount(BigDecimal.ZERO)
                .penaltyAmount(BigDecimal.ZERO)
                .cgst(BigDecimal.ZERO)
                .sgst(BigDecimal.ZERO)
                .totalAmount(total)
                .dueDate(invoice.getDueDate())
                .status("GENERATED")
                .invoice(invoice)
                .processedAt(LocalDateTime.now())
                .build());

        return new InvoiceBundle(invoice, item);
    }

    private static BigDecimal positiveOrDefault(BigDecimal v, BigDecimal fallback) {
        return (v != null && v.compareTo(BigDecimal.ZERO) >= 0) ? v : fallback;
    }

    private static boolean hasSuperAdminRole(UserPrincipal principal) {
        return principal != null && principal.getAuthorities().stream()
                .anyMatch(a -> "ROLE_SUPER_ADMIN".equals(a.getAuthority()));
    }

    private static boolean isSocietyOrPlatformAdmin(UserPrincipal principal) {
        if (hasSuperAdminRole(principal)) return true;
        return principal.getAuthorities().stream().anyMatch(a -> {
            String auth = a.getAuthority();
            return "ROLE_ADMIN".equals(auth)
                    || "ROLE_COMMUNITY_ADMIN".equals(auth)
                    || "ROLE_SOCIETY_ADMIN".equals(auth);
        });
    }

    private static boolean isSecurityOrAdmin(UserPrincipal principal) {
        if (isSocietyOrPlatformAdmin(principal)) return true;
        return principal != null && principal.getAuthorities().stream().anyMatch(a -> {
            String auth = a.getAuthority();
            return "ROLE_GUARD".equals(auth)
                    || "ROLE_SECURITY_GUARD".equals(auth)
                    || "ROLE_SECURITY_STAFF".equals(auth);
        });
    }

    private boolean readBool(String key, boolean fallback) {
        return environment != null ? environment.getProperty(key, Boolean.class, fallback) : fallback;
    }

    private static void requireSameCommunityUnlessSuperAdmin(UserPrincipal principal, Community targetCommunity) {
        if (hasSuperAdminRole(principal)) return;
        Long targetCommId = targetCommunity != null ? targetCommunity.getId() : null;
        if (principal.getCommunityId() == null || !principal.getCommunityId().equals(targetCommId)) {
            throw new AccessDeniedException("Cross-community simulator access denied.");
        }
    }

    public record WalletTopupRequest(BigDecimal amount, Long residentUserId, String note) {}
    public record SettleOrderRequest(String outcome, String failureReason) {}
    public record SampleInvoiceRequest(
            Long residentUserId,
            BigDecimal maintenanceAmount,
            BigDecimal sinkingFund,
            BigDecimal waterCharges,
            BigDecimal parkingCharges) {}
    public record AnprSimulationRequest(Long communityId, String gateId, String direction, String plateNumber, Double confidence) {}
    public record WearableSimulationRequest(Long residentUserId, String provider, String metricType, BigDecimal value, String unit) {}
    public record CampusDevicePunchRequest(Long institutionId, Long branchId, Long studentId, String method, String eventType) {}
    public record SeedFreshCityRequest(String code, String name, String state) {}
    record InvoiceBundle(Invoice invoice, BillingRunLineItem lineItem) {}
}
