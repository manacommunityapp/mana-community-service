package com.manacommunity.api.finance.office;

import com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand;
import com.manacommunity.api.cfbos.accounting.event.FinancialPostingEvent;
import com.manacommunity.api.cfbos.shared.enums.SourceModule;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.finance.service.InvoiceSettlementService;
import com.manacommunity.api.model.Invoice;
import com.manacommunity.api.payments.model.PaymentGateway;
import com.manacommunity.api.repository.InvoiceRepository;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Set;

/** A resident says they paid at the office or by transfer; the office checks it and books the payment. */
@Service
@RequiredArgsConstructor
public class OfflinePaymentService {

    static final Set<String> MODES = Set.of("CASH", "CHEQUE", "EFT", "UPI", "OTHER");

    private final OfflinePaymentClaimRepository claims;
    private final InvoiceRepository invoices;
    private final InvoiceSettlementService settlement;

    @Autowired(required = false)
    private ApplicationEventPublisher eventPublisher;

    public record Submission(Long invoiceId, String mode, BigDecimal amount, String referenceNo, String paidOn,
                             String proofUrl, String note) {
    }

    @Transactional
    public OfflinePaymentClaim submit(AppUser resident, Submission request, LocalDate today) {
        Long communityId = FinanceOffice.communityOf(resident);
        Invoice invoice = request.invoiceId() == null ? null : invoices.findByIdAndCommunityId(request.invoiceId(), communityId).orElse(null);
        if (invoice == null || invoice.getResident() == null || !invoice.getResident().getId().equals(resident.getId())) {
            throw new ResourceNotFoundException("Invoice", request.invoiceId());
        }
        String mode = request.mode() == null ? "" : request.mode().trim().toUpperCase();
        if (!MODES.contains(mode)) {
            throw new InvalidInputException("Say how you paid: cash, cheque, bank transfer, UPI or other.");
        }
        if (!mode.equals("CASH") && !mode.equals("OTHER") && blank(request.referenceNo()) == null) {
            throw new InvalidInputException("Give the cheque number or transaction reference.");
        }
        BigDecimal amount = request.amount();
        if (amount == null || amount.signum() <= 0 || amount.stripTrailingZeros().scale() > 2) {
            throw new InvalidInputException("Enter a positive amount in rupees and paise.");
        }
        LocalDate paidOn = parseDate(request.paidOn());
        if (paidOn.isAfter(today)) {
            throw new InvalidInputException("The payment date cannot be in the future.");
        }
        BigDecimal open = settlement.outstanding(invoice);
        BigDecimal alreadyClaimed = claims.findByInvoiceIdAndStatus(invoice.getId(), OfflinePaymentClaim.Status.PENDING).stream()
                .map(OfflinePaymentClaim::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (amount.compareTo(open.subtract(alreadyClaimed)) > 0) {
            throw new InvalidInputException("Only Rs " + open.subtract(alreadyClaimed).max(BigDecimal.ZERO).toPlainString()
                    + " of this invoice is not already covered by a payment waiting to be checked.");
        }
        return claims.save(OfflinePaymentClaim.builder()
                .communityId(communityId).invoiceId(invoice.getId()).residentId(resident.getId())
                .residentName(resident.getFullName()).flatNumber(resident.getFlatNo())
                .mode(mode).amount(amount).referenceNo(blank(request.referenceNo())).paidOn(paidOn)
                .proofUrl(proof(request.proofUrl())).note(blank(request.note()))
                .status(OfflinePaymentClaim.Status.PENDING).createdAt(LocalDateTime.now()).build());
    }

    @Transactional(readOnly = true)
    public List<OfflinePaymentClaim> list(AppUser user, OfflinePaymentClaim.Status status) {
        Long communityId = FinanceOffice.communityOf(user);
        if (!FinanceOffice.is(user)) {
            return claims.findByCommunityIdAndResidentIdOrderByCreatedAtDesc(communityId, user.getId());
        }
        return status == null ? claims.findByCommunityIdOrderByCreatedAtDesc(communityId)
                : claims.findByCommunityIdAndStatusOrderByCreatedAtAsc(communityId, status);
    }

    /** Verifying books the payment against the invoice; rejecting needs a reason the resident can read. */
    @Transactional
    public OfflinePaymentClaim decide(AppUser office, Long id, boolean approve, String note) {
        Long communityId = FinanceOffice.require(office);
        OfflinePaymentClaim claim = claims.findById(id)
                .filter(c -> communityId.equals(c.getCommunityId()))
                .orElseThrow(() -> new ResourceNotFoundException("OfflinePaymentClaim", id));
        if (claim.getStatus() != OfflinePaymentClaim.Status.PENDING) {
            throw new InvalidInputException("This payment was already " + claim.getStatus().name().toLowerCase() + ".");
        }
        if (!approve && blank(note) == null) {
            throw new InvalidInputException("Say why the payment is rejected.");
        }
        if (approve) {
            Invoice invoice = invoices.findByIdAndCommunityId(claim.getInvoiceId(), communityId)
                    .orElseThrow(() -> new ResourceNotFoundException("Invoice", claim.getInvoiceId()));
            if (claim.getAmount().compareTo(settlement.outstanding(invoice)) > 0) {
                throw new InvalidInputException("The invoice now owes less than this payment. Reject it or ask the resident to resubmit.");
            }
            settlement.record(invoice, claim.getAmount(), PaymentGateway.MANUAL, claim.getResidentId());
            if (eventPublisher != null && claim.getAmount() != null && claim.getAmount().signum() > 0
                    && claim.getId() != null) {
                FinancialPostingCommand.PaymentChannel channel = "CASH".equalsIgnoreCase(claim.getMode())
                        ? FinancialPostingCommand.PaymentChannel.CASH
                        : FinancialPostingCommand.PaymentChannel.BANK;
                eventPublisher.publishEvent(new FinancialPostingEvent(FinancialPostingCommand.builder()
                        .communityId(communityId)
                        .sourceModule(SourceModule.MAINTENANCE)
                        .sourceDocumentType("OFFLINE_PAYMENT_CLAIM")
                        .sourceDocumentId(claim.getId())
                        .postingType(FinancialPostingCommand.PostingType.PAYMENT_CAPTURED)
                        .paymentChannel(channel)
                        .baseAmount(claim.getAmount())
                        .entryDate(claim.getPaidOn() != null ? claim.getPaidOn() : LocalDate.now())
                        .narration("Offline payment verified (" + (claim.getMode() != null ? claim.getMode() : "MANUAL")
                                + ") claim #" + claim.getId() + " for invoice #" + claim.getInvoiceId())
                        .clearReceivable(true)
                        .build()));
            }
        }
        claim.setStatus(approve ? OfflinePaymentClaim.Status.VERIFIED : OfflinePaymentClaim.Status.REJECTED);
        claim.setDecidedBy(office.getFullName());
        claim.setDecidedAt(LocalDateTime.now());
        claim.setDecisionNote(blank(note));
        return claims.save(claim);
    }

    /** Proof is a link to a file already uploaded to Mana; anything else is refused. */
    private static String proof(String url) {
        String value = blank(url);
        if (value == null) {
            return null;
        }
        if (!(value.startsWith("https://") || value.startsWith("/")) || value.contains(" ")) {
            throw new InvalidInputException("The proof must be an uploaded file.");
        }
        return value;
    }

    private static LocalDate parseDate(String value) {
        try {
            return LocalDate.parse(value == null ? "" : value.trim());
        } catch (DateTimeParseException e) {
            throw new InvalidInputException("Give the payment date as yyyy-mm-dd.");
        }
    }

    private static String blank(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
