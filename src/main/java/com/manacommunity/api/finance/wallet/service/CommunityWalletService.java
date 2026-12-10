package com.manacommunity.api.finance.wallet.service;

import com.manacommunity.api.finance.wallet.dto.WalletDtos.*;
import com.manacommunity.api.finance.wallet.entity.*;
import com.manacommunity.api.finance.wallet.repository.*;
import com.manacommunity.api.repository.InvoiceRepository;
import com.manacommunity.api.booking.repository.ResourceBookingRepository;
import com.manacommunity.api.payments.config.RazorpayProperties;
import com.manacommunity.api.payments.exception.PaymentVerificationException;
import com.manacommunity.api.platform.audit.AuditJournalService;
import com.manacommunity.api.payments.exception.PaymentGatewayException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import com.razorpay.Order;
import com.razorpay.RazorpayClient;
import com.razorpay.RazorpayException;
import org.json.JSONObject;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class CommunityWalletService {

    private static final String TXN_TYPE_TOPUP = "TOPUP";
    private static final String STATUS_PENDING   = "PENDING";
    private static final String STATUS_COMPLETED = "COMPLETED";
    private static final String STATUS_REVERSED  = "REVERSED";

    private final CommunityResidentWalletRepository walletRepo;
    private final CommunityWalletTransactionRepository txnRepo;
    private final CommunityWalletCreditLineRepository creditRepo;
    private final AuditJournalService audit;
    private final RazorpayProperties razorpayProperties;

    @Autowired(required = false)
    private RazorpayClient razorpayClient;

    @Autowired(required = false)
    private InvoiceRepository invoiceRepository;

    @Autowired(required = false)
    private ResourceBookingRepository bookingRepository;

    /** Used only to take row locks when consuming a top-up or reversing a transaction. */
    @PersistenceContext
    private EntityManager entityManager;

    @Transactional
    public CommunityResidentWallet getOrCreateWallet(Long residentId, Long communityId) {
        return walletRepo.findByResidentIdAndCommunityId(residentId, communityId)
                .orElseGet(() -> walletRepo.save(CommunityResidentWallet.builder()
                        .residentId(residentId)
                        .communityId(communityId)
                        .build()));
    }

    // ── gateway signature verification ─────────────────────────────────────

    /**
     * True when a usable Razorpay secret is configured.
     *
     * <p>The placeholder values shipped in {@code application.yaml} do not count:
     * with them, every verification attempt is rejected (fail closed).
     */
    public boolean isGatewayVerificationConfigured() {
        String secret = razorpayProperties.getKeySecret();
        return razorpayProperties.isEnabled()
                && secret != null
                && !secret.isBlank()
                && !secret.toLowerCase().startsWith("placeholder");
    }

    /**
     * Verifies a Razorpay checkout signature — {@code HMAC-SHA256(orderId + "|" + paymentId)}
     * keyed with {@code app.razorpay.key-secret}, compared in constant time.
     *
     * <p>This is the single signature check shared by wallet top-ups and maintenance
     * invoice settlement. It lives here (rather than in {@code RazorpayPaymentService})
     * because that service's verifier is private and its bean only exists when
     * {@code app.razorpay.enabled=true}; this method must be callable — and must
     * reject — even when the gateway is switched off.
     *
     * @throws PaymentVerificationException (HTTP 400) when the signature is missing,
     *         malformed, mismatched, or when no gateway secret is configured.
     */
    public void requireVerifiedGatewaySignature(String orderId, String paymentId, String signature) {
        if (!isGatewayVerificationConfigured()) {
            log.error("SECURITY: payment verification attempted while no Razorpay secret is configured "
                    + "(app.razorpay.enabled={}) — rejecting.", razorpayProperties.isEnabled());
            throw new PaymentVerificationException(
                    "Payment gateway verification is not configured; payments cannot be confirmed.");
        }
        if (isBlank(orderId) || isBlank(paymentId) || isBlank(signature)) {
            throw new PaymentVerificationException(
                    "orderId, paymentId and signature are all required to confirm a payment.");
        }

        byte[] provided;
        try {
            provided = HexFormat.of().parseHex(signature.trim().toLowerCase());
        } catch (IllegalArgumentException e) {
            throw new PaymentVerificationException("Payment signature is malformed.");
        }

        byte[] expected = hmacSha256(orderId + "|" + paymentId, razorpayProperties.getKeySecret());
        if (!MessageDigest.isEqual(expected, provided)) {
            log.warn("SECURITY: gateway signature mismatch for orderId={} paymentId={}", orderId, paymentId);
            throw new PaymentVerificationException(
                    "Payment verification failed. If money was deducted it will be refunded automatically.");
        }
    }

    private byte[] hmacSha256(String payload, String secret) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            log.error("HMAC-SHA256 computation failed", e);
            throw new PaymentVerificationException("Payment verification could not be completed.");
        }
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    // ── top-up ─────────────────────────────────────────────────────────────

    /**
     * Starts a top-up: persists a PENDING ledger row holding the requested amount and
     * the gateway reference, and returns the Razorpay Checkout order details.
     *
     * <p>The amount lives in that row from now on — {@link #confirmTopup} reads it from
     * there and never from the client. The gateway's order id is stored as the
     * {@code externalTxnRef}, because confirmation requires the signed order id to match it.
     */
    @Transactional
    public TopupInitResult initiateTopup(Long residentId, Long communityId,
                                         BigDecimal amount, String paymentMethod) {
        if (communityId == null) {
            throw new IllegalArgumentException("A community is required for wallet top-ups");
        }
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Top-up amount must be positive");
        }
        final BigDecimal normalizedAmount;
        final long amountInMinorUnits;
        try {
            normalizedAmount = amount.setScale(2, RoundingMode.UNNECESSARY);
            amountInMinorUnits = normalizedAmount.movePointRight(2).longValueExact();
        } catch (ArithmeticException ex) {
            throw new IllegalArgumentException("Top-up amount must fit in two decimal places and the gateway limit", ex);
        }
        if (!razorpayProperties.isEnabled() || !isGatewayVerificationConfigured() || razorpayClient == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Wallet top-ups are unavailable because the Razorpay gateway is not configured.");
        }

        CommunityResidentWallet wallet = getOrCreateWallet(residentId, communityId);
        String receipt = "wallet_" + residentId + "_" + UUID.randomUUID().toString().replace("-", "");
        JSONObject orderRequest = new JSONObject()
                .put("amount", amountInMinorUnits)
                .put("currency", razorpayProperties.getCurrency())
                .put("receipt", receipt)
                .put("payment_capture", 1)
                .put("notes", new JSONObject()
                        .put("purpose", "COMMUNITY_WALLET_TOPUP")
                        .put("residentId", residentId)
                        .put("communityId", communityId));

        final String orderId;
        try {
            Order order = razorpayClient.orders.create(orderRequest);
            orderId = order.get("id");
            if (orderId == null || orderId.isBlank()) {
                throw new PaymentGatewayException("Payment gateway returned an invalid order.");
            }
        } catch (RazorpayException e) {
            log.error("Failed to create wallet top-up order for resident={} community={}", residentId, communityId, e);
            throw new PaymentGatewayException("Payment gateway could not create the top-up order.", e);
        }

        CommunityWalletTransaction pending = CommunityWalletTransaction.builder()
                .walletId(wallet.getId())
                .communityId(wallet.getCommunityId())
                .txnType(TXN_TYPE_TOPUP)
                .direction("CREDIT")
                .amount(normalizedAmount)
                .balanceAfter(wallet.getBalance())
                .description("Wallet top-up (awaiting gateway confirmation)")
                .paymentMethod("RAZORPAY")
                .externalTxnRef(orderId)
                .status(STATUS_PENDING)
                .initiatedAt(OffsetDateTime.now())
                .build();
        txnRepo.save(pending);

        log.info("Wallet top-up order created: resident={} community={} amount={} orderId={}",
                residentId, communityId, normalizedAmount, orderId);
        return new TopupInitResult(null, orderId, STATUS_PENDING, orderId,
                razorpayProperties.getKeyId(), normalizedAmount, razorpayProperties.getCurrency());
    }

    /**
     * Confirms a top-up after the gateway callback and credits the wallet.
     *
     * <p>Guarantees:
     * <ul>
     *   <li>the credited amount comes from the PENDING row created by
     *       {@link #initiateTopup}, never from the caller;</li>
     *   <li>the gateway signature must verify, and the signed order id must be the
     *       reference of that pending row, so a signature cannot be replayed onto
     *       another top-up;</li>
     *   <li>the pending row is locked FOR UPDATE and may be consumed exactly once —
     *       a unique index (V503) also forbids a second COMPLETED top-up for the
     *       same reference at the database level;</li>
     *   <li>the pending row must belong to the caller's own wallet and community.</li>
     * </ul>
     *
     * @return the now-COMPLETED top-up ledger row
     */
    @Transactional
    public CommunityWalletTransaction confirmTopup(Long residentId, Long communityId,
                                                   String externalTxnRef,
                                                   String gatewayOrderId,
                                                   String gatewayPaymentId,
                                                   String gatewaySignature) {
        if (isBlank(externalTxnRef)) {
            throw new IllegalArgumentException("externalTxnRef is required");
        }
        String ref = externalTxnRef.trim();

        CommunityWalletTransaction pending = txnRepo.findByExternalTxnRef(ref)
                .filter(t -> TXN_TYPE_TOPUP.equals(t.getTxnType()))
                .orElseThrow(() -> new IllegalArgumentException("Unknown top-up reference: " + ref));

        CommunityResidentWallet wallet = walletRepo.findById(pending.getWalletId())
                .orElseThrow(() -> new IllegalStateException("Wallet not found for top-up " + ref));
        if (!wallet.getResidentId().equals(residentId) || !wallet.getCommunityId().equals(communityId)) {
            log.warn("SECURITY: resident {} (community {}) tried to confirm top-up {} of wallet {}",
                    residentId, communityId, ref, pending.getWalletId());
            throw new AccessDeniedException("This top-up belongs to another resident.");
        }

        // Lock the pending row so two concurrent callbacks cannot both credit it.
        entityManager.lock(pending, LockModeType.PESSIMISTIC_WRITE);
        entityManager.refresh(pending);

        if (!STATUS_PENDING.equals(pending.getStatus())) {
            log.info("Top-up {} already processed (status={}) — returning existing row", ref, pending.getStatus());
            return pending;
        }

        // The signed order must be this top-up's own gateway reference.
        if (!ref.equals(gatewayOrderId == null ? null : gatewayOrderId.trim())) {
            log.warn("SECURITY: top-up {} confirmation carried a signature for order {}", ref, gatewayOrderId);
            throw new PaymentVerificationException(
                    "The signed payment does not belong to this top-up reference.");
        }
        requireVerifiedGatewaySignature(gatewayOrderId, gatewayPaymentId, gatewaySignature);

        BigDecimal amount = pending.getAmount();
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalStateException("Top-up " + ref + " has no positive amount to credit.");
        }

        wallet.setBalance(wallet.getBalance().add(amount));
        wallet.setUpdatedAt(OffsetDateTime.now());
        walletRepo.save(wallet);

        pending.setStatus(STATUS_COMPLETED);
        pending.setBalanceAfter(wallet.getBalance());
        pending.setDescription("Wallet top-up");
        pending.setCompletedAt(OffsetDateTime.now());
        CommunityWalletTransaction saved = txnRepo.save(pending);

        audit.recordFinancial("TOPUP", "CommunityWallet", wallet.getId().toString(),
                wallet.getCommunityId(), "CREDIT " + amount + " ref=" + ref);
        log.info("Top-up {} confirmed: wallet={} amount={} newBalance={}",
                ref, wallet.getId(), amount, wallet.getBalance());
        return saved;
    }

    /** Debits part of a maintenance invoice. The caller books it against the invoice in the same transaction. */
    @Transactional
    public CommunityWalletTransaction payInvoicePortion(Long residentId, Long communityId,
                                                        Long invoiceId, BigDecimal amount) {
        requirePositiveAmount(amount);
        if (invoiceRepository == null) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Invoice payment integration is unavailable");
        var invoice = invoiceRepository.findByIdAndCommunityId(invoiceId, communityId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Invoice not found"));
        if (invoice.getResident() == null || !residentId.equals(invoice.getResident().getId())) {
            throw new AccessDeniedException("Invoice belongs to another resident");
        }
        CommunityResidentWallet wallet = getOrCreateWallet(residentId, communityId);
        debit(wallet, amount, "INVOICE");
        return recordLedger(wallet, "MAINTENANCE_PAYMENT", "DEBIT", amount,
                "INVOICE", invoiceId, "Part payment of maintenance invoice #" + invoiceId, "WALLET", null);
    }

    /** Pay maintenance invoice; falls back to credit line if balance insufficient. */
    @Transactional
    public CommunityWalletTransaction payInvoice(Long residentId, Long communityId,
                                                   Long invoiceId, BigDecimal amount) {
        requirePositiveAmount(amount);
        if (invoiceRepository == null) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Invoice payment integration is unavailable");
        var invoice = invoiceRepository.findByIdAndCommunityId(invoiceId, communityId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Invoice not found"));
        if (invoice.getResident() == null || !residentId.equals(invoice.getResident().getId())) {
            throw new AccessDeniedException("Invoice belongs to another resident");
        }
        if (!"UNPAID".equalsIgnoreCase(invoice.getStatus()) && !"OVERDUE".equalsIgnoreCase(invoice.getStatus())) {
            throw new IllegalStateException("Invoice is not awaiting full payment");
        }
        if (invoice.getTotalAmount() == null || invoice.getTotalAmount().compareTo(amount) != 0) {
            throw new IllegalArgumentException("Payment amount must match the invoice total");
        }
        CommunityResidentWallet wallet = getOrCreateWallet(residentId, communityId);
        debit(wallet, amount, "INVOICE");
        invoice.setStatus("PAID");
        invoice.setPaidAt(java.time.LocalDateTime.now());
        invoiceRepository.save(invoice);
        return recordLedger(wallet, "MAINTENANCE_PAYMENT", "DEBIT", amount,
                "INVOICE", invoiceId, "Maintenance invoice #" + invoiceId, "WALLET", null);
    }

    /** Takes money from the resident's advance wallet to top up their prepaid meter. The caller adds it to the meter. */
    @Transactional
    public CommunityWalletTransaction payMeterRecharge(Long residentId, Long communityId, Long meterId, BigDecimal amount) {
        requirePositiveAmount(amount);
        CommunityResidentWallet wallet = getOrCreateWallet(residentId, communityId);
        debit(wallet, amount, "METER_RECHARGE");
        return recordLedger(wallet, "METER_RECHARGE", "DEBIT", amount,
                "METER", meterId, "Prepaid meter recharge, meter " + meterId, "WALLET", null);
    }

    @Transactional
    public CommunityWalletTransaction payBooking(Long residentId, Long communityId,
                                                  Long bookingId, BigDecimal amount) {
        requirePositiveAmount(amount);
        if (bookingRepository == null) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Booking payment integration is unavailable");
        var booking = bookingRepository.findById(bookingId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Booking not found"));
        Long bookingCommunityId = booking.getResource() != null && booking.getResource().getCommunity() != null
                ? booking.getResource().getCommunity().getId()
                : booking.getCommunity() != null ? booking.getCommunity().getId() : null;
        if (!communityId.equals(bookingCommunityId)) throw new AccessDeniedException("Booking belongs to another community");
        if (booking.getBookedBy() == null || !residentId.equals(booking.getBookedBy().getId())) {
            throw new AccessDeniedException("Booking belongs to another resident");
        }
        if (booking.getPaymentStatus() != com.manacommunity.api.booking.entity.enums.PaymentStatus.PENDING
                && booking.getPaymentStatus() != com.manacommunity.api.booking.entity.enums.PaymentStatus.INITIATED) {
            throw new IllegalStateException("Booking is not awaiting payment");
        }
        if (booking.getTotalAmount() == null || booking.getTotalAmount().compareTo(amount) != 0) {
            throw new IllegalArgumentException("Payment amount must match the booking total");
        }
        CommunityResidentWallet wallet = getOrCreateWallet(residentId, communityId);
        debit(wallet, amount, "BOOKING");
        booking.setPaymentStatus(com.manacommunity.api.booking.entity.enums.PaymentStatus.PAID);
        bookingRepository.save(booking);
        return recordLedger(wallet, "AMENITY_BOOKING", "DEBIT", amount,
                "BOOKING", bookingId, "Amenity booking #" + bookingId, "WALLET", null);
    }

    @Transactional
    public CommunityWalletTransaction settleGroupExpense(Long residentId, Long communityId,
                                                          Long expenseId, BigDecimal amount) {
        CommunityResidentWallet wallet = getOrCreateWallet(residentId, communityId);
        debit(wallet, amount, "GROUP_EXPENSE");
        return recordLedger(wallet, "GROUP_EXPENSE_SETTLE", "DEBIT", amount,
                "GROUP_EXPENSE", expenseId, "Group expense #" + expenseId, "WALLET", null);
    }

    /** Admin/committee approves a credit line for a resident. */
    @Transactional
    public CommunityWalletCreditLine approveCreditLine(Long residentId, Long communityId,
                                                        BigDecimal amount, Long approvedBy,
                                                        int repaymentDays) {
        CommunityResidentWallet wallet = getOrCreateWallet(residentId, communityId);
        wallet.setCreditLimit(wallet.getCreditLimit().add(amount));
        walletRepo.save(wallet);
        CommunityWalletCreditLine line = CommunityWalletCreditLine.builder()
                .walletId(wallet.getId())
                .approvedBy(approvedBy)
                .approvedAmount(amount)
                .repaymentDays(repaymentDays)
                .expiresAt(OffsetDateTime.now().plusDays(repaymentDays))
                .build();
        audit.recordFinancial("CREDIT_LINE_APPROVED", "CommunityWallet", wallet.getId().toString(),
                communityId, "amount=" + amount + " approvedBy=" + approvedBy);
        return creditRepo.save(line);
    }

    /**
     * FM/admin issues a refund — reverses the original transaction exactly once.
     *
     * <p>Rejects a transaction that is already REVERSED, one that is not a completed
     * debit, and one that belongs to another community. The original is marked
     * REVERSED in the same transaction as the credit, so a repeated call cannot
     * grow the balance.
     *
     * @param callerCommunityId the community of the acting admin — must match the
     *                          transaction's community
     */
    @Transactional
    public CommunityWalletTransaction refund(Long originalTxnId, Long callerCommunityId, String reason) {
        if (callerCommunityId == null) {
            throw new AccessDeniedException("No community is associated with this account.");
        }
        CommunityWalletTransaction original = txnRepo.findById(originalTxnId)
                .orElseThrow(() -> new IllegalArgumentException("Transaction not found: " + originalTxnId));

        if (!callerCommunityId.equals(original.getCommunityId())) {
            log.warn("SECURITY: community {} attempted to refund transaction {} of community {}",
                    callerCommunityId, originalTxnId, original.getCommunityId());
            throw new AccessDeniedException("This transaction belongs to another community.");
        }

        // Lock the row so two concurrent refunds cannot both see it as refundable.
        entityManager.lock(original, LockModeType.PESSIMISTIC_WRITE);
        entityManager.refresh(original);

        if (STATUS_REVERSED.equals(original.getStatus())) {
            throw new IllegalStateException("Transaction " + originalTxnId + " has already been refunded.");
        }
        if (!STATUS_COMPLETED.equals(original.getStatus())) {
            throw new IllegalStateException(
                    "Only completed transactions can be refunded (status=" + original.getStatus() + ").");
        }
        if (!"DEBIT".equals(original.getDirection())) {
            throw new IllegalStateException("Only a debit can be refunded, not a " + original.getDirection() + ".");
        }

        CommunityResidentWallet wallet = walletRepo.findById(original.getWalletId())
                .orElseThrow(() -> new IllegalStateException("Wallet not found"));

        original.setStatus(STATUS_REVERSED);
        txnRepo.save(original);

        wallet.setBalance(wallet.getBalance().add(original.getAmount()));
        wallet.setUpdatedAt(OffsetDateTime.now());
        walletRepo.save(wallet);

        log.info("Refund issued for txn {} (wallet {} amount {}): {}",
                originalTxnId, wallet.getId(), original.getAmount(), reason);
        return recordLedger(wallet, "REFUND", "CREDIT", original.getAmount(),
                original.getReferenceType(), original.getReferenceId(),
                "Refund: " + reason, null, null);
    }

    /** Sets how much of the resident's advance is kept for maintenance bills. */
    @Transactional
    public CommunityResidentWallet keepForMaintenance(Long residentId, Long communityId, BigDecimal amount) {
        if (amount == null || amount.signum() < 0 || amount.stripTrailingZeros().scale() > 2) {
            throw new IllegalArgumentException("Give an amount of zero or more, in rupees and paise.");
        }
        CommunityResidentWallet wallet = getOrCreateWallet(residentId, communityId);
        entityManager.lock(wallet, LockModeType.PESSIMISTIC_WRITE);
        entityManager.refresh(wallet);
        if (amount.compareTo(wallet.getBalance()) > 0) {
            throw new IllegalArgumentException("That is more than the advance held.");
        }
        wallet.setMaintenanceBalance(amount);
        wallet.setUpdatedAt(OffsetDateTime.now());
        audit.recordFinancial("ADVANCE_MARKED", "CommunityWallet", wallet.getId().toString(),
                communityId, "maintenance=" + amount);
        return walletRepo.save(wallet);
    }

    public BigDecimal getBalance(Long residentId, Long communityId) {
        return getOrCreateWallet(residentId, communityId).getBalance();
    }

    public Page<CommunityWalletTransaction> getTransactionHistory(Long residentId, Long communityId, Pageable p) {
        CommunityResidentWallet wallet = getOrCreateWallet(residentId, communityId);
        return txnRepo.findByWalletIdOrderByInitiatedAtDesc(wallet.getId(), p);
    }

    public Page<CommunityWalletTransaction> getCommunityLedger(Long communityId, String type, Pageable p) {
        if (type != null && !type.isBlank()) {
            return txnRepo.findByCommunityIdAndTxnTypeOrderByInitiatedAtDesc(communityId, type, p);
        }
        return txnRepo.findByCommunityIdOrderByInitiatedAtDesc(communityId, p);
    }

    /** Looks up a top-up ledger row by its gateway reference (used to report duplicates). */
    public Optional<CommunityWalletTransaction> findTopupByReference(String externalTxnRef) {
        if (isBlank(externalTxnRef)) {
            return Optional.empty();
        }
        return txnRepo.findByExternalTxnRef(externalTxnRef.trim())
                .filter(t -> TXN_TYPE_TOPUP.equals(t.getTxnType()));
    }

    // ── private helpers ────────────────────────────────────────────────────

    /** Must run inside an active @Transactional. Deducts balance; uses credit if needed. */
    private void debit(CommunityResidentWallet wallet, BigDecimal amount, String context) {
        requirePositiveAmount(amount);
        // Lock the row before reading so concurrent debits don't both see the same balance.
        entityManager.lock(wallet, LockModeType.PESSIMISTIC_WRITE);
        entityManager.refresh(wallet);
        // A maintenance bill may use the whole balance, maintenance advance first. Anything else may use
        // only the general advance.
        boolean maintenance = "INVOICE".equals(context);
        BigDecimal spendable = maintenance ? wallet.getBalance() : wallet.generalAdvance();
        BigDecimal kept = wallet.maintenanceAdvance();
        if (spendable.compareTo(amount) >= 0) {
            wallet.setBalance(wallet.getBalance().subtract(amount));
            wallet.setMaintenanceBalance(maintenance ? kept.subtract(amount).max(BigDecimal.ZERO) : kept);
        } else {
            BigDecimal shortfall = amount.subtract(spendable);
            BigDecimal available = wallet.getCreditLimit().subtract(
                    creditRepo.findByWalletIdAndStatus(wallet.getId(), "ACTIVE")
                              .stream().map(l -> l.getDrawnAmount())
                              .reduce(BigDecimal.ZERO, BigDecimal::add));
            if (available.compareTo(shortfall) < 0) {
                throw new IllegalStateException(
                        "Insufficient balance and credit limit for " + context);
            }
            wallet.setBalance(wallet.getBalance().subtract(spendable));
            wallet.setMaintenanceBalance(maintenance ? BigDecimal.ZERO : kept);
            // mark drawdown on first active credit line
            creditRepo.findByWalletIdAndStatus(wallet.getId(), "ACTIVE").stream().findFirst()
                    .ifPresent(line -> {
                        line.setDrawnAmount(line.getDrawnAmount().add(shortfall));
                        creditRepo.save(line);
                    });
        }
        wallet.setUpdatedAt(OffsetDateTime.now());
        walletRepo.save(wallet);
    }

    private static void requirePositiveAmount(BigDecimal amount) {
        if (amount == null || amount.signum() <= 0 || amount.scale() > 2) {
            throw new IllegalArgumentException("Payment amount must be positive and use at most two decimal places");
        }
    }

    /** Append ledger entry — Propagation.MANDATORY enforced by calling methods being @Transactional. */
    @Transactional(propagation = Propagation.MANDATORY)
    public CommunityWalletTransaction recordLedger(CommunityResidentWallet wallet,
                                                    String txnType, String direction,
                                                    BigDecimal amount,
                                                    String refType, Long refId,
                                                    String description,
                                                    String paymentMethod,
                                                    String externalRef) {
        CommunityWalletTransaction txn = CommunityWalletTransaction.builder()
                .walletId(wallet.getId())
                .communityId(wallet.getCommunityId())
                .txnType(txnType)
                .direction(direction)
                .amount(amount)
                .balanceAfter(wallet.getBalance())
                .referenceType(refType)
                .referenceId(refId)
                .description(description)
                .paymentMethod(paymentMethod)
                .externalTxnRef(externalRef)
                .status(STATUS_COMPLETED)
                .completedAt(OffsetDateTime.now())
                .build();
        audit.recordFinancial(txnType, "CommunityWallet", wallet.getId().toString(),
                wallet.getCommunityId(), direction + " " + amount);
        return txnRepo.save(txn);
    }
}
