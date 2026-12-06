package com.manacommunity.api.finance.office;

import com.manacommunity.api.model.Invoice;
import com.manacommunity.api.finance.service.InvoiceSettlementService;
import com.manacommunity.api.finance.wallet.entity.CommunityResidentWallet;
import com.manacommunity.api.finance.wallet.repository.CommunityResidentWalletRepository;
import com.manacommunity.api.repository.InvoiceRepository;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** For each flat: what is owed, what has been paid in advance and what deposits are held. */
@Service
@RequiredArgsConstructor
public class PositionReportService {

    private static final Set<String> OPEN = Set.of("UNPAID", "OVERDUE", "PARTIAL");
    private static final String NO_FLAT = "(no flat)";

    private final InvoiceRepository invoices;
    private final InvoiceSettlementService settlement;
    private final CommunityResidentWalletRepository wallets;
    private final SocietyDepositRepository deposits;

    public record Row(String flat, BigDecimal dues, BigDecimal advance, BigDecimal depositsHeld, BigDecimal net) {
    }

    public record Position(BigDecimal totalDues, BigDecimal totalAdvance, BigDecimal totalDeposits, List<Row> rows) {
    }

    @Transactional(readOnly = true)
    public Position position(AppUser office) {
        Long communityId = FinanceOffice.require(office);
        Map<String, BigDecimal[]> byFlat = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);

        List<Invoice> open = invoices.findByCommunityId(communityId).stream()
                .filter(i -> i.getStatus() != null && OPEN.contains(i.getStatus()))
                .toList();
        Map<Long, BigDecimal> paid = settlement.paidFor(open);
        for (Invoice invoice : open) {
            BigDecimal owed = InvoiceSettlementService.owed(invoice, paid.getOrDefault(invoice.getId(), BigDecimal.ZERO));
            if (owed.signum() > 0) {
                BigDecimal[] slot = slot(byFlat, flatOf(invoice.getResident()));
                slot[0] = slot[0].add(owed);
            }
        }
        for (CommunityResidentWallet wallet : wallets.findByCommunityIdAndBalanceGreaterThanOrderByBalanceDesc(communityId, BigDecimal.ZERO)) {
            BigDecimal[] slot = slot(byFlat, flatByResident(wallet.getResidentId(), open));
            slot[1] = slot[1].add(wallet.getBalance());
        }
        for (SocietyDeposit d : deposits.findByCommunityIdAndStatus(communityId, SocietyDeposit.Status.HELD)) {
            BigDecimal[] slot = slot(byFlat, d.getFlatNumber());
            slot[2] = slot[2].add(d.getAmount());
        }

        BigDecimal dues = BigDecimal.ZERO;
        BigDecimal advance = BigDecimal.ZERO;
        BigDecimal held = BigDecimal.ZERO;
        List<Row> rows = new ArrayList<>();
        for (Map.Entry<String, BigDecimal[]> e : byFlat.entrySet()) {
            BigDecimal[] v = e.getValue();
            rows.add(new Row(e.getKey(), v[0], v[1], v[2], v[0].subtract(v[1])));
            dues = dues.add(v[0]);
            advance = advance.add(v[1]);
            held = held.add(v[2]);
        }
        return new Position(dues, advance, held, rows);
    }

    private static BigDecimal[] slot(Map<String, BigDecimal[]> map, String flat) {
        return map.computeIfAbsent(flat, k -> new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO});
    }

    private static String flatOf(AppUser resident) {
        return resident == null || resident.getFlatNo() == null || resident.getFlatNo().isBlank()
                ? NO_FLAT : resident.getFlatNo().trim();
    }

    private static String flatByResident(Long residentId, List<Invoice> known) {
        for (Invoice i : known) {
            if (i.getResident() != null && residentId.equals(i.getResident().getId())) return flatOf(i.getResident());
        }
        return NO_FLAT;
    }
}
