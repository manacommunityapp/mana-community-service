package com.manacommunity.api.cfbos.integrations.service;

import com.manacommunity.api.model.Invoice;
import com.manacommunity.api.repository.InvoiceRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;

@Service
public class QuickBooksExportService {

    @Autowired(required = false)
    private InvoiceRepository invoiceRepository;

    public String exportIifVouchers(Long communityId, LocalDate fromDate, LocalDate toDate) {
        LocalDate end = toDate != null ? toDate : LocalDate.now();
        LocalDate start = fromDate != null ? fromDate : end.minusMonths(1);

        StringBuilder sb = new StringBuilder();
        sb.append("!TRNS\tTRNSID\tTRNSTYPE\tDATE\tACCNT\tNAME\tAMOUNT\tMEMO\n");
        sb.append("!SPL\tSPLID\tTRNSTYPE\tDATE\tACCNT\tNAME\tAMOUNT\tMEMO\n");
        sb.append("!ENDTRNS\n");

        if (invoiceRepository != null && communityId != null) {
            List<Invoice> paidInvoices = invoiceRepository
                    .findByCommunityIdAndStatusOrderByGeneratedAtDesc(communityId, "PAID", PageRequest.of(0, 5000))
                    .getContent();
            for (Invoice inv : paidInvoices) {
                LocalDate txDate = inv.getPaidAt() != null
                        ? inv.getPaidAt().toLocalDate()
                        : (inv.getGeneratedAt() != null ? inv.getGeneratedAt().toLocalDate() : end);
                if (txDate.isBefore(start) || txDate.isAfter(end)) {
                    continue;
                }
                BigDecimal amount = inv.getTotalAmount() != null
                        ? inv.getTotalAmount().setScale(2, RoundingMode.HALF_UP)
                        : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
                String flatOrUser = inv.getResident() != null && inv.getResident().getFlatNo() != null
                        ? inv.getResident().getFlatNo()
                        : "Resident";
                String memo = ("Maintenance Receipt " + (inv.getInvoiceNumber() != null ? inv.getInvoiceNumber() : inv.getId()))
                        .replace('\t', ' ');

                sb.append("TRNS\t\tGENERAL JOURNAL\t").append(txDate)
                        .append("\tHDFC Operating\t").append(flatOrUser)
                        .append('\t').append(amount.toPlainString())
                        .append('\t').append(memo).append('\n');
                sb.append("SPL\t\tGENERAL JOURNAL\t").append(txDate)
                        .append("\tMaintenance Income\t").append(flatOrUser)
                        .append("\t-").append(amount.toPlainString())
                        .append('\t').append(memo).append('\n');
                sb.append("ENDTRNS\n");
            }
        }

        return sb.toString();
    }
}
