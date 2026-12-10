package com.manacommunity.api.finance.office;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import com.manacommunity.api.finance.posting.RegisterPostingService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;

/** The register of deposits held for flats, and the refund when a flat hands them back. */
@Service
@RequiredArgsConstructor
public class SocietyDepositService {

    private final SocietyDepositRepository deposits;

    /** Posts to the society's accounts when the office has switched that on. */
    @Autowired(required = false)
    private RegisterPostingService posting;

    public record Input(String flatNumber, Long residentId, String payerName, String kind, BigDecimal amount,
                        String receivedOn, String payMode, String reference, String notes) {
    }

    public record Refund(BigDecimal deductions, String deductionReason, String refundedOn, String refundMode) {
    }

    public record Register(BigDecimal held, BigDecimal refunded, BigDecimal withheld, int heldCount,
                           List<SocietyDeposit> deposits) {
    }

    @Transactional(readOnly = true)
    public Register register(AppUser office, SocietyDeposit.Status status) {
        Long communityId = FinanceOffice.require(office);
        List<SocietyDeposit> all = deposits.findByCommunityIdOrderByReceivedOnDescIdDesc(communityId);
        BigDecimal held = BigDecimal.ZERO;
        BigDecimal refunded = BigDecimal.ZERO;
        BigDecimal withheld = BigDecimal.ZERO;
        int heldCount = 0;
        for (SocietyDeposit d : all) {
            if (d.getStatus() == SocietyDeposit.Status.HELD) {
                held = held.add(d.getAmount());
                heldCount++;
            } else {
                refunded = refunded.add(d.getRefundedAmount() == null ? BigDecimal.ZERO : d.getRefundedAmount());
                withheld = withheld.add(d.getDeductions());
            }
        }
        List<SocietyDeposit> shown = status == null ? all : all.stream().filter(d -> d.getStatus() == status).toList();
        return new Register(held, refunded, withheld, heldCount, shown);
    }

    @Transactional
    public SocietyDeposit record(AppUser office, Input in) {
        Long communityId = FinanceOffice.require(office);
        if (in.flatNumber() == null || in.flatNumber().isBlank()) {
            throw new InvalidInputException("Say which flat the deposit is for.");
        }
        if (in.amount() == null || in.amount().signum() <= 0) {
            throw new InvalidInputException("The deposit must be more than zero.");
        }
        String kind = in.kind() == null || in.kind().isBlank() ? "SECURITY" : in.kind().trim().toUpperCase();
        if (kind.length() > 30) {
            throw new InvalidInputException("The kind of deposit is too long.");
        }
        LocalDate received = in.receivedOn() == null || in.receivedOn().isBlank() ? LocalDate.now() : date(in.receivedOn());
        if (received.isAfter(LocalDate.now())) {
            throw new InvalidInputException("A deposit cannot be received in the future.");
        }
        SocietyDeposit saved = deposits.save(SocietyDeposit.builder()
                .communityId(communityId).flatNumber(in.flatNumber().trim()).residentId(in.residentId())
                .payerName(trim(in.payerName(), 150)).kind(kind).amount(in.amount()).receivedOn(received)
                .payMode(trim(in.payMode(), 20)).reference(trim(in.reference(), 80)).notes(trim(in.notes(), 300))
                .createdBy(office.getFullName()).createdAt(LocalDateTime.now()).build());
        if (posting != null) {
            posting.depositReceived(saved);
        }
        return saved;
    }

    /** Hands the deposit back less any deductions. A deposit can be refunded once. */
    @Transactional
    public SocietyDeposit refund(AppUser office, Long id, Refund in) {
        Long communityId = FinanceOffice.require(office);
        SocietyDeposit deposit = deposits.findById(id).filter(d -> d.getCommunityId().equals(communityId))
                .orElseThrow(() -> new ResourceNotFoundException("Deposit", "id", String.valueOf(id)));
        if (deposit.getStatus() != SocietyDeposit.Status.HELD) {
            throw new InvalidInputException("This deposit was already refunded.");
        }
        BigDecimal deductions = in.deductions() == null ? BigDecimal.ZERO : in.deductions();
        if (deductions.signum() < 0 || deductions.compareTo(deposit.getAmount()) > 0) {
            throw new InvalidInputException("Deductions must be between zero and the deposit of " + deposit.getAmount() + ".");
        }
        if (deductions.signum() > 0 && (in.deductionReason() == null || in.deductionReason().isBlank())) {
            throw new InvalidInputException("Say why money is being kept back.");
        }
        LocalDate on = in.refundedOn() == null || in.refundedOn().isBlank() ? LocalDate.now() : date(in.refundedOn());
        if (on.isBefore(deposit.getReceivedOn())) {
            throw new InvalidInputException("The refund cannot be before the deposit was received.");
        }
        deposit.setDeductions(deductions);
        deposit.setDeductionReason(trim(in.deductionReason(), 300));
        deposit.setRefundedAmount(deposit.getAmount().subtract(deductions));
        deposit.setRefundedOn(on);
        deposit.setRefundMode(trim(in.refundMode(), 20));
        deposit.setStatus(SocietyDeposit.Status.REFUNDED);
        SocietyDeposit refunded = deposits.save(deposit);
        if (posting != null) {
            posting.depositRefunded(refunded);
        }
        return refunded;
    }

    private static LocalDate date(String value) {
        try {
            return LocalDate.parse(value.trim());
        } catch (DateTimeParseException e) {
            throw new InvalidInputException("Dates look like 2026-12-31.");
        }
    }

    private static String trim(String value, int max) {
        if (value == null || value.isBlank()) return null;
        String v = value.trim();
        return v.length() > max ? v.substring(0, max) : v;
    }
}
