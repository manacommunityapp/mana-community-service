package com.manacommunity.api.finance.service;

import com.lowagie.text.Document;
import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import com.manacommunity.api.cfbos.invoice.entity.CfbosInvoice;
import com.manacommunity.api.cfbos.invoice.entity.CfbosInvoiceLine;
import com.manacommunity.api.governance.entity.NocRequest;
import com.manacommunity.api.model.Invoice;
import org.springframework.stereotype.Service;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Generates real binary {@code application/pdf} documents via OpenPDF
 * for Tax Invoices, Payment Receipts, and Governance NOCs.
 */
@Service
public class ErpPdfGeneratorService {

    private static final Font TITLE_FONT = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 16, new Color(22, 52, 92));
    private static final Font HEADER_FONT = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 10, Color.WHITE);
    private static final Font LABEL_FONT = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 10, Color.BLACK);
    private static final Font BODY_FONT = FontFactory.getFont(FontFactory.HELVETICA, 10, Color.BLACK);

    public record InvoiceLineRow(String description, String hsnSac, BigDecimal amount) {}

    /** What a society adds to its invoices: its own name and address, GSTIN, a footer and a UPI payment QR. */
    public record InvoiceBranding(String societyName, String address, String gstin, String footerText,
                                  String upiId, boolean showUpiQr) {}

    public byte[] generateMaintenanceInvoicePdf(Invoice inv) {
        return generateMaintenanceInvoicePdf(inv, BigDecimal.ZERO);
    }

    /** @param arrears still unpaid on this account's earlier invoices; shown with the amount now payable */
    public byte[] generateMaintenanceInvoicePdf(Invoice inv, BigDecimal arrears) {
        return generateMaintenanceInvoicePdf(inv, arrears, null);
    }

    /** @param branding the society's own letterhead, footer and payment QR; null prints the plain invoice */
    public byte[] generateMaintenanceInvoicePdf(Invoice inv, BigDecimal arrears, InvoiceBranding branding) {
        BigDecimal taxable = safe(inv.getTaxableAmount());
        BigDecimal cgst = safe(inv.getCgst());
        BigDecimal sgst = safe(inv.getSgst());
        BigDecimal total = safe(inv.getTotalAmount());
        String residentName = inv.getResident() != null && inv.getResident().getFullName() != null
                ? inv.getResident().getFullName() : "Resident";
        String flatNo = inv.getResident() != null && inv.getResident().getFlatNo() != null
                ? inv.getResident().getFlatNo() : "-";
        String communityName = inv.getCommunity() != null && inv.getCommunity().getName() != null
                ? inv.getCommunity().getName() : "Resident Welfare Association";
        LocalDate issueDate = inv.getGeneratedAt() != null ? inv.getGeneratedAt().toLocalDate() : LocalDate.now();
        return generateTaxInvoicePdf(
                communityName,
                inv.getInvoiceNumber() != null ? inv.getInvoiceNumber() : "INV-" + inv.getId(),
                issueDate,
                inv.getDueDate(),
                residentName + " (Unit " + flatNo + ")",
                inv.getStatus() != null ? inv.getStatus() : "UNPAID",
                List.of(new InvoiceLineRow("Society Maintenance & Community Charges", "9995", taxable)),
                taxable, cgst, sgst, total, safe(arrears), branding,
                "PAID".equalsIgnoreCase(inv.getStatus()) || "CANCELLED".equalsIgnoreCase(inv.getStatus())
                        ? BigDecimal.ZERO : total.add(safe(arrears)));
    }

    public byte[] generateCfbosInvoicePdf(CfbosInvoice inv) {
        List<InvoiceLineRow> rows = inv.getLines() != null && !inv.getLines().isEmpty()
                ? inv.getLines().stream()
                        .map((CfbosInvoiceLine l) -> new InvoiceLineRow(
                                l.getDescription() != null ? l.getDescription() : "Maintenance Charge",
                                l.getHsnSacCode() != null ? l.getHsnSacCode() : "9995",
                                safe(l.getAmount())))
                        .toList()
                : List.of(new InvoiceLineRow("Maintenance Charge", "9995", safe(inv.getTaxableAmount())));
        return generateTaxInvoicePdf(
                "Mana Community Society ERP",
                inv.getInvoiceNumber(),
                inv.getInvoiceDate(),
                inv.getDueDate(),
                "Resident #" + inv.getResidentId() + " / Property #" + inv.getPropertyId(),
                inv.getStatus() != null ? inv.getStatus().name() : "ISSUED",
                rows,
                safe(inv.getTaxableAmount()),
                safe(inv.getCgstAmount()),
                safe(inv.getSgstAmount()),
                safe(inv.getTotalAmount()));
    }

    public byte[] generateTaxInvoicePdf(String issuerName,
                                        String invoiceNumber,
                                        LocalDate invoiceDate,
                                        LocalDate dueDate,
                                        String billTo,
                                        String status,
                                        List<InvoiceLineRow> lines,
                                        BigDecimal taxable,
                                        BigDecimal cgst,
                                        BigDecimal sgst,
                                        BigDecimal totalAmount) {
        return generateTaxInvoicePdf(issuerName, invoiceNumber, invoiceDate, dueDate, billTo, status, lines,
                taxable, cgst, sgst, totalAmount, BigDecimal.ZERO);
    }

    private byte[] generateTaxInvoicePdf(String issuerName,
                                         String invoiceNumber,
                                         LocalDate invoiceDate,
                                         LocalDate dueDate,
                                         String billTo,
                                         String status,
                                         List<InvoiceLineRow> lines,
                                         BigDecimal taxable,
                                         BigDecimal cgst,
                                         BigDecimal sgst,
                                         BigDecimal totalAmount,
                                         BigDecimal arrears) {
        return generateTaxInvoicePdf(issuerName, invoiceNumber, invoiceDate, dueDate, billTo, status, lines,
                taxable, cgst, sgst, totalAmount, arrears, null, BigDecimal.ZERO);
    }

    private byte[] generateTaxInvoicePdf(String issuerName,
                                         String invoiceNumber,
                                         LocalDate invoiceDate,
                                         LocalDate dueDate,
                                         String billTo,
                                         String status,
                                         List<InvoiceLineRow> lines,
                                         BigDecimal taxable,
                                         BigDecimal cgst,
                                         BigDecimal sgst,
                                         BigDecimal totalAmount,
                                         BigDecimal arrears,
                                         InvoiceBranding branding,
                                         BigDecimal amountDue) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document doc = new Document(PageSize.A4, 36, 36, 40, 36);
        try {
            PdfWriter.getInstance(doc, out);
            doc.open();
            String heading = branding != null && branding.societyName() != null && !branding.societyName().isBlank()
                    ? branding.societyName() : issuerName;
            doc.add(new Paragraph(heading + " — TAX INVOICE", TITLE_FONT));
            if (branding != null && branding.address() != null && !branding.address().isBlank()) {
                doc.add(new Paragraph(branding.address(), BODY_FONT));
            }
            if (branding != null && branding.gstin() != null && !branding.gstin().isBlank()) {
                doc.add(new Paragraph("GSTIN: " + branding.gstin(), BODY_FONT));
            }
            doc.add(new Paragraph(" "));
            doc.add(new Paragraph("Invoice No: " + nullSafe(invoiceNumber), LABEL_FONT));
            doc.add(new Paragraph("Bill To: " + nullSafe(billTo), BODY_FONT));
            doc.add(new Paragraph("Invoice Date: " + nullSafe(invoiceDate) + "   |   Due Date: " + nullSafe(dueDate), BODY_FONT));
            doc.add(new Paragraph("Status: " + nullSafe(status), LABEL_FONT));
            doc.add(new Paragraph(" "));

            PdfPTable table = new PdfPTable(3);
            table.setWidthPercentage(100);
            table.setWidths(new float[]{5.5f, 1.5f, 2.5f});
            addHeaderCell(table, "Description");
            addHeaderCell(table, "HSN/SAC");
            addHeaderCell(table, "Amount (INR)");

            for (InvoiceLineRow r : lines) {
                table.addCell(new Phrase(nullSafe(r.description()), BODY_FONT));
                table.addCell(new Phrase(nullSafe(r.hsnSac()), BODY_FONT));
                table.addCell(new Phrase(formatMoney(r.amount()), BODY_FONT));
            }
            if (safe(cgst).compareTo(BigDecimal.ZERO) > 0) {
                table.addCell(new Phrase("CGST (9%)", BODY_FONT));
                table.addCell(new Phrase("9995", BODY_FONT));
                table.addCell(new Phrase(formatMoney(cgst), BODY_FONT));
            }
            if (safe(sgst).compareTo(BigDecimal.ZERO) > 0) {
                table.addCell(new Phrase("SGST (9%)", BODY_FONT));
                table.addCell(new Phrase("9995", BODY_FONT));
                table.addCell(new Phrase(formatMoney(sgst), BODY_FONT));
            }
            doc.add(table);
            doc.add(new Paragraph(" "));
            doc.add(new Paragraph("Subtotal / Taxable Base: INR " + formatMoney(taxable), BODY_FONT));
            if (arrears.signum() > 0) {
                doc.add(new Paragraph("This Invoice: INR " + formatMoney(totalAmount), LABEL_FONT));
                doc.add(new Paragraph("Unpaid From Earlier Invoices: INR " + formatMoney(arrears), BODY_FONT));
                doc.add(new Paragraph("Total Outstanding Including Arrears: INR " + formatMoney(safe(totalAmount).add(arrears)), LABEL_FONT));
            } else {
                doc.add(new Paragraph("Total Payable: INR " + formatMoney(totalAmount), LABEL_FONT));
            }
            if (branding != null && branding.showUpiQr() && branding.upiId() != null && !branding.upiId().isBlank()
                    && amountDue != null && amountDue.signum() > 0) {
                String note = nullSafe(invoiceNumber);
                com.lowagie.text.Image qr = com.lowagie.text.Image.getInstance(UpiQr.png(
                        UpiQr.payload(branding.upiId(), heading, amountDue, note), 220));
                qr.scaleAbsolute(110, 110);
                doc.add(new Paragraph(" "));
                doc.add(qr);
                doc.add(new Paragraph("Scan with any UPI app to pay INR " + formatMoney(amountDue) + " to " + branding.upiId(), BODY_FONT));
            }
            if (branding != null && branding.footerText() != null && !branding.footerText().isBlank()) {
                doc.add(new Paragraph(" "));
                doc.add(new Paragraph(branding.footerText(), BODY_FONT));
            }
        } catch (java.io.IOException e) {
            throw new IllegalStateException("Could not build the invoice PDF", e);
        } finally {
            doc.close();
        }
        return out.toByteArray();
    }

    public byte[] generateReceiptPdf(String receiptNumber,
                                     String invoiceNumber,
                                     LocalDateTime paidAt,
                                     String payerName,
                                     String flatNo,
                                     String paymentMode,
                                     BigDecimal amount) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document doc = new Document(PageSize.A4, 36, 36, 40, 36);
        try {
            PdfWriter.getInstance(doc, out);
            doc.open();
            doc.add(new Paragraph("PAYMENT RECEIPT", TITLE_FONT));
            doc.add(new Paragraph(" "));
            doc.add(new Paragraph("Receipt Number: " + nullSafe(receiptNumber), LABEL_FONT));
            doc.add(new Paragraph("Invoice Reference: " + nullSafe(invoiceNumber), BODY_FONT));
            doc.add(new Paragraph("Received From: " + nullSafe(payerName) + " (Unit " + nullSafe(flatNo) + ")", BODY_FONT));
            doc.add(new Paragraph("Payment Date: " + nullSafe(paidAt != null ? paidAt.toLocalDate() : LocalDate.now()), BODY_FONT));
            doc.add(new Paragraph("Payment Mode: " + nullSafe(paymentMode), BODY_FONT));
            doc.add(new Paragraph("Amount Paid: INR " + formatMoney(amount), LABEL_FONT));
            doc.add(new Paragraph(" "));
            doc.add(new Paragraph("This is a system-generated receipt.", BODY_FONT));
        } finally {
            doc.close();
        }
        return out.toByteArray();
    }

    public byte[] generateNocPdf(NocRequest noc) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document doc = new Document(PageSize.A4, 36, 36, 40, 36);
        try {
            PdfWriter.getInstance(doc, out);
            doc.open();
            doc.add(new Paragraph("NO OBJECTION CERTIFICATE (NOC)", TITLE_FONT));
            doc.add(new Paragraph(" "));
            doc.add(new Paragraph("NOC Number: " + nullSafe(noc.getNocNumber() != null ? noc.getNocNumber() : "PENDING-" + noc.getId()), LABEL_FONT));
            doc.add(new Paragraph("Community ID: " + nullSafe(noc.getCommunityId()), BODY_FONT));
            doc.add(new Paragraph("Resident ID: " + nullSafe(noc.getResidentId()), BODY_FONT));
            doc.add(new Paragraph("NOC Type: " + nullSafe(noc.getNocType()), BODY_FONT));
            doc.add(new Paragraph("Status: " + nullSafe(noc.getStatus()), LABEL_FONT));
            doc.add(new Paragraph("Valid Until: " + nullSafe(noc.getValidUntil()), BODY_FONT));
            doc.add(new Paragraph(" "));
            doc.add(new Paragraph("Details: " + nullSafe(noc.getDescription()), BODY_FONT));
            if (noc.getReviewerNotes() != null && !noc.getReviewerNotes().isBlank()) {
                doc.add(new Paragraph("Committee Remarks: " + noc.getReviewerNotes(), BODY_FONT));
            }
        } finally {
            doc.close();
        }
        return out.toByteArray();
    }

    private static void addHeaderCell(PdfPTable table, String text) {
        PdfPCell cell = new PdfPCell(new Phrase(text, HEADER_FONT));
        cell.setBackgroundColor(new Color(22, 52, 92));
        cell.setPadding(6f);
        table.addCell(cell);
    }

    private static BigDecimal safe(BigDecimal val) {
        return val != null ? val.setScale(2, RoundingMode.HALF_UP) : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
    }

    private static String formatMoney(BigDecimal val) {
        return safe(val).toPlainString();
    }

    private static String nullSafe(Object obj) {
        return obj != null ? String.valueOf(obj) : "-";
    }
}
