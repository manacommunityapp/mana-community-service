package com.manacommunity.api.finance.office;

import com.manacommunity.api.model.Invoice;
import com.manacommunity.api.payments.entity.PaymentOrder;
import com.manacommunity.api.payments.model.PaymentOrderStatus;
import com.manacommunity.api.payments.model.PaymentReferenceType;
import com.manacommunity.api.payments.repository.PaymentOrderRepository;
import com.manacommunity.api.finance.wallet.entity.CommunityResidentWallet;
import com.manacommunity.api.finance.wallet.repository.CommunityResidentWalletRepository;
import com.manacommunity.api.repository.InvoiceRepository;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** One flat's account in date order: bills raised, payments received, deposits taken and refunded, and what is held in advance. */
@Service
@RequiredArgsConstructor
public class FlatStatementService {

    private final InvoiceRepository invoices;
    private final PaymentOrderRepository orders;
    private final SocietyDepositRepository deposits;
    private final CommunityResidentWalletRepository wallets;

    public record Line(LocalDate date, String kind, String description, BigDecimal charged, BigDecimal paid,
                       BigDecimal balance) {
    }

    public record Statement(String flat, List<Line> lines, BigDecimal billed, BigDecimal received, BigDecimal owed,
                            BigDecimal advance, BigDecimal depositsHeld) {
    }

    @Transactional(readOnly = true)
    public Statement forFlat(AppUser office, String flat, LocalDate from, LocalDate to) {
        Long communityId = FinanceOffice.require(office);
        String wanted = flat == null ? "" : flat.trim();
        if (wanted.isEmpty()) {
            throw new com.manacommunity.api.exception.InvalidInputException("Say which flat.");
        }

        List<Invoice> bills = invoices.findByCommunityId(communityId).stream()
                .filter(i -> i.getResident() != null && i.getResident().getFlatNo() != null
                        && i.getResident().getFlatNo().trim().equalsIgnoreCase(wanted))
                .toList();

        List<Entry> entries = new ArrayList<>();
        java.util.Set<Long> residents = new java.util.HashSet<>();
        for (Invoice bill : bills) {
            residents.add(bill.getResident().getId());
            LocalDate raised = bill.getGeneratedAt() != null ? bill.getGeneratedAt().toLocalDate()
                    : bill.getDueDate() != null ? bill.getDueDate() : LocalDate.now();
            String label = bill.getInvoiceNumber() != null ? bill.getInvoiceNumber() : "#" + bill.getId();
            entries.add(new Entry(raised, 0, "BILL", "Invoice " + label, orZero(bill.getTotalAmount()), BigDecimal.ZERO));
            for (PaymentOrder paid : orders.findByReferenceTypeAndReferenceId(PaymentReferenceType.MAINTENANCE_BILL, bill.getId())) {
                if (paid.getStatus() == PaymentOrderStatus.SUCCESS || paid.getStatus() == PaymentOrderStatus.PARTIALLY_REFUNDED) {
                    LocalDate on = paid.getCreatedAt() != null ? paid.getCreatedAt().toLocalDate() : raised;
                    entries.add(new Entry(on, 1, "PAYMENT", "Payment for " + label + " (" + paid.getGateway() + ")",
                            BigDecimal.ZERO, orZero(paid.getAmount())));
                }
            }
        }
        BigDecimal held = BigDecimal.ZERO;
        for (SocietyDeposit d : deposits.findByCommunityIdOrderByReceivedOnDescIdDesc(communityId)) {
            if (!d.getFlatNumber().trim().equalsIgnoreCase(wanted)) continue;
            // a deposit is money held for the flat, not a bill; it is listed but kept out of the balance
            entries.add(new Entry(d.getReceivedOn(), 2, "DEPOSIT", d.getKind().toLowerCase().replace('_', ' ') + " deposit received", BigDecimal.ZERO, BigDecimal.ZERO));
            if (d.getStatus() == SocietyDeposit.Status.REFUNDED && d.getRefundedOn() != null) {
                entries.add(new Entry(d.getRefundedOn(), 3, "DEPOSIT", "Deposit refunded " + d.getRefundedAmount()
                        + (d.getDeductions().signum() > 0 ? ", kept back " + d.getDeductions() : ""), BigDecimal.ZERO, BigDecimal.ZERO));
            } else {
                held = held.add(d.getAmount());
            }
            if (d.getResidentId() != null) residents.add(d.getResidentId());
        }

        entries.sort(Comparator.comparing(Entry::date).thenComparingInt(Entry::order));
        BigDecimal running = BigDecimal.ZERO;
        BigDecimal billed = BigDecimal.ZERO;
        BigDecimal received = BigDecimal.ZERO;
        List<Line> lines = new ArrayList<>();
        for (Entry e : entries) {
            running = running.add(e.charged()).subtract(e.paid());
            billed = billed.add(e.charged());
            received = received.add(e.paid());
            boolean inRange = (from == null || !e.date().isBefore(from)) && (to == null || !e.date().isAfter(to));
            if (inRange) {
                lines.add(new Line(e.date(), e.kind(), e.description(), e.charged(), e.paid(), running));
            }
        }

        BigDecimal advance = BigDecimal.ZERO;
        for (CommunityResidentWallet wallet : wallets.findByCommunityIdAndBalanceGreaterThanOrderByBalanceDesc(communityId, BigDecimal.ZERO)) {
            if (residents.contains(wallet.getResidentId())) advance = advance.add(wallet.getBalance());
        }
        return new Statement(wanted, lines, billed, received, running.max(BigDecimal.ZERO), advance, held);
    }

    private record Entry(LocalDate date, int order, String kind, String description, BigDecimal charged, BigDecimal paid) {
    }

    private static BigDecimal orZero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }
}
