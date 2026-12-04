package com.manacommunity.api.cfbos.integrations.service;

import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

import com.manacommunity.api.finance.entity.GeneralLedgerEntry;
import com.manacommunity.api.finance.repository.GeneralLedgerEntryRepository;
import com.manacommunity.api.model.Invoice;
import com.manacommunity.api.repository.InvoiceRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;

@Service
public class TallyXmlExportService {

    @Autowired(required = false)
    private InvoiceRepository invoiceRepository;

    @Autowired(required = false)
    private GeneralLedgerEntryRepository generalLedgerEntryRepository;

    public String exportReceiptVouchers(Long communityId, LocalDate fromDate, LocalDate toDate) {
        LocalDate end = toDate != null ? toDate : LocalDate.now();
        LocalDate start = fromDate != null ? fromDate : end.minusMonths(1);
        DateTimeFormatter fmt = DateTimeFormatter.ofPattern("yyyyMMdd");

        StringBuilder vouchers = new StringBuilder();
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
                BigDecimal amt = inv.getTotalAmount() != null
                        ? inv.getTotalAmount().setScale(2, RoundingMode.HALF_UP)
                        : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
                if (amt.compareTo(BigDecimal.ZERO) <= 0) {
                    continue;
                }
                String flat = inv.getResident() != null && inv.getResident().getFlatNo() != null
                        ? escapeXml(inv.getResident().getFlatNo())
                        : "Resident";
                String narration = escapeXml("Receipt " + (inv.getInvoiceNumber() != null ? inv.getInvoiceNumber() : inv.getId()) + " - " + flat);
                appendReceiptVoucher(vouchers, txDate.format(fmt), narration, amt);
            }
        }

        if (vouchers.isEmpty() && generalLedgerEntryRepository != null && communityId != null) {
            List<GeneralLedgerEntry> entries = generalLedgerEntryRepository.findByCommunityIdOrderByEntryDateDesc(communityId);
            for (GeneralLedgerEntry entry : entries) {
                if (entry.getEntryDate() == null || entry.getEntryDate().isBefore(start) || entry.getEntryDate().isAfter(end)) {
                    continue;
                }
                if (entry.getCredit() != null && entry.getCredit().compareTo(BigDecimal.ZERO) > 0
                        && ("PAYMENT".equalsIgnoreCase(entry.getReferenceType()) || "CHEQUE_CLEAR".equalsIgnoreCase(entry.getReferenceType()))) {
                    BigDecimal amt = entry.getCredit().setScale(2, RoundingMode.HALF_UP);
                    String narration = escapeXml(entry.getDescription() != null ? entry.getDescription() : "Community Receipt");
                    appendReceiptVoucher(vouchers, entry.getEntryDate().format(fmt), narration, amt);
                }
            }
        }

        if (vouchers.isEmpty()) {
            // Preserve structural Tally voucher envelope with 0.00 amount rather than fabricating static ₹5,500 dues
            appendReceiptVoucher(vouchers, end.format(fmt), "No posted receipts in selected period",
                    BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
        }

        return "<ENVELOPE>\n" +
                "  <HEADER>\n" +
                "    <TALLYREQUEST>Import Data</TALLYREQUEST>\n" +
                "  </HEADER>\n" +
                "  <BODY>\n" +
                "    <IMPORTDATA>\n" +
                "      <REQUESTDESC>\n" +
                "        <REPORTNAME>Vouchers</REPORTNAME>\n" +
                "      </REQUESTDESC>\n" +
                "      <REQUESTDATA>\n" +
                "        <TALLYMESSAGE xmlns:UDF=\"TallyUDF\">\n" +
                vouchers +
                "        </TALLYMESSAGE>\n" +
                "      </REQUESTDATA>\n" +
                "    </IMPORTDATA>\n" +
                "  </BODY>\n" +
                "</ENVELOPE>";
    }

    private static void appendReceiptVoucher(StringBuilder sb, String dtStr, String narration, BigDecimal amt) {
        String formatted = amt.toPlainString();
        sb.append("          <VOUCHER VCHTYPE=\"Receipt\" ACTION=\"Create\">\n")
                .append("            <DATE>").append(dtStr).append("</DATE>\n")
                .append("            <NARRATION>").append(narration).append("</NARRATION>\n")
                .append("            <VOUCHERTYPENAME>Receipt</VOUCHERTYPENAME>\n")
                .append("            <ALLLEDGERENTRIES.LIST>\n")
                .append("              <LEDGERNAME>HDFC Bank Operating A/c</LEDGERNAME>\n")
                .append("              <ISDEEMEDPOSITIVE>Yes</ISDEEMEDPOSITIVE>\n")
                .append("              <AMOUNT>-").append(formatted).append("</AMOUNT>\n")
                .append("            </ALLLEDGERENTRIES.LIST>\n")
                .append("            <ALLLEDGERENTRIES.LIST>\n")
                .append("              <LEDGERNAME>Maintenance Income</LEDGERNAME>\n")
                .append("              <ISDEEMEDPOSITIVE>No</ISDEEMEDPOSITIVE>\n")
                .append("              <AMOUNT>").append(formatted).append("</AMOUNT>\n")
                .append("            </ALLLEDGERENTRIES.LIST>\n")
                .append("          </VOUCHER>\n");
    }

    private static String escapeXml(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&apos;");
    }
}
