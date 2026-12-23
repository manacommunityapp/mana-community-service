package com.manacommunity.api.vendor.gst;

import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.Rectangle;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;

/** A4 tax invoice / bill of supply with the particulars GST Rule 46 asks for. */
final class GstInvoicePdf {
    private GstInvoicePdf() {}

    private static final Font TITLE = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 14);
    private static final Font BOLD = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 9);
    private static final Font TEXT = FontFactory.getFont(FontFactory.HELVETICA, 9);
    private static final Font SMALL = FontFactory.getFont(FontFactory.HELVETICA, 8, new Color(90, 90, 110));
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd MMM yyyy");

    static byte[] render(VendorGstInvoiceService.InvoiceView v, VendorSalesInvoice inv) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document doc = new Document(PageSize.A4, 32, 32, 32, 32);
        PdfWriter.getInstance(doc, out);
        doc.open();
        boolean tax = VendorSalesInvoice.TAX_INVOICE.equals(v.documentType());
        Paragraph title = new Paragraph(tax ? "TAX INVOICE" : "BILL OF SUPPLY", TITLE);
        title.setAlignment(Element.ALIGN_CENTER);
        doc.add(title);
        if ("CANCELLED".equals(v.status())) {
            Paragraph c = new Paragraph("CANCELLED: " + v.cancelReason(), FontFactory.getFont(FontFactory.HELVETICA_BOLD, 10, new Color(186, 26, 26)));
            c.setAlignment(Element.ALIGN_CENTER);
            doc.add(c);
        }
        doc.add(new Paragraph(" ", SMALL));

        PdfPTable head = new PdfPTable(2);
        head.setWidthPercentage(100);
        head.addCell(block("Supplier", inv.getSupplierName(),
                (inv.getSupplierAddress() == null ? "" : inv.getSupplierAddress() + "\n")
                        + (inv.getSupplierGstin() != null ? "GSTIN: " + inv.getSupplierGstin() + "\n" : "Not registered for GST\n")
                        + "State: " + GstRules.STATES.get(inv.getSupplierState()) + " (" + inv.getSupplierState() + ")"));
        head.addCell(block("Invoice", v.invoiceNumber(),
                "Date: " + DATE.format(v.invoiceDate()) + "\nPlace of supply: " + v.placeOfSupplyName() + " (" + v.placeOfSupply() + ")"));
        head.addCell(block("Bill to", v.buyerName(),
                (inv.getBuyerAddress() == null ? "" : inv.getBuyerAddress() + "\n")
                        + (v.buyerGstin() != null ? "GSTIN: " + v.buyerGstin() + "\n" : "")
                        + (v.buyerPhone() != null ? "Phone: " + v.buyerPhone() : "")));
        PdfPCell blank = new PdfPCell(new Phrase(""));
        blank.setBorder(Rectangle.NO_BORDER);
        head.addCell(blank);
        doc.add(head);
        doc.add(new Paragraph(" ", SMALL));

        boolean intra = v.igstTotal().signum() == 0;
        String[] cols = tax
                ? (intra ? new String[]{"#", "Item", "HSN/SAC", "Qty", "Rate", "Taxable", "GST %", "CGST", "SGST"}
                         : new String[]{"#", "Item", "HSN/SAC", "Qty", "Rate", "Taxable", "GST %", "IGST"})
                : new String[]{"#", "Item", "HSN/SAC", "Qty", "Rate", "Amount"};
        PdfPTable t = new PdfPTable(cols.length);
        t.setWidthPercentage(100);
        float[] widths = new float[cols.length];
        for (int k = 0; k < cols.length; k++) widths[k] = k == 1 ? 4f : (k == 0 ? 0.6f : 1.4f);
        t.setWidths(widths);
        for (String c : cols) {
            PdfPCell h = new PdfPCell(new Phrase(c, BOLD));
            h.setBackgroundColor(new Color(234, 237, 255));
            t.addCell(h);
        }
        int n = 1;
        for (var l : v.lines()) {
            t.addCell(cell(String.valueOf(n++), false));
            t.addCell(cell(l.description(), false));
            t.addCell(cell(l.hsnSac() == null ? "" : l.hsnSac(), false));
            t.addCell(cell(l.quantity().stripTrailingZeros().toPlainString() + (l.unit() == null ? "" : " " + l.unit()), true));
            t.addCell(cell(rupees(l.rate()), true));
            t.addCell(cell(rupees(l.taxableValue()), true));
            if (tax) {
                t.addCell(cell(l.gstRate().stripTrailingZeros().toPlainString(), true));
                if (intra) {
                    t.addCell(cell(rupees(l.cgst()), true));
                    t.addCell(cell(rupees(l.sgst()), true));
                } else {
                    t.addCell(cell(rupees(l.igst()), true));
                }
            }
        }
        doc.add(t);

        PdfPTable totals = new PdfPTable(2);
        totals.setWidthPercentage(45);
        totals.setHorizontalAlignment(Element.ALIGN_RIGHT);
        total(totals, "Taxable value", v.taxableTotal());
        if (tax && intra) { total(totals, "CGST", v.cgstTotal()); total(totals, "SGST", v.sgstTotal()); }
        if (tax && !intra) total(totals, "IGST", v.igstTotal());
        if (v.roundOff().signum() != 0) total(totals, "Round off", v.roundOff());
        PdfPCell gl = new PdfPCell(new Phrase("Total", BOLD));
        PdfPCell gv = new PdfPCell(new Phrase(rupees(v.grandTotal()), BOLD));
        gv.setHorizontalAlignment(Element.ALIGN_RIGHT);
        totals.addCell(gl);
        totals.addCell(gv);
        doc.add(new Paragraph(" ", SMALL));
        doc.add(totals);
        doc.add(new Paragraph(v.amountInWords(), BOLD));
        if (v.notes() != null) doc.add(new Paragraph("Notes: " + v.notes(), TEXT));
        if (!tax) doc.add(new Paragraph("Supplier not registered under GST; no tax charged.", SMALL));
        doc.add(new Paragraph(" ", SMALL));
        doc.add(new Paragraph("This is a computer-generated invoice made with Mana Partner.", SMALL));
        doc.close();
        return out.toByteArray();
    }

    private static PdfPCell block(String label, String name, String body) {
        PdfPCell c = new PdfPCell();
        c.setPadding(6f);
        c.setBorderColor(new Color(200, 205, 230));
        c.addElement(new Paragraph(label.toUpperCase(), SMALL));
        c.addElement(new Paragraph(name, BOLD));
        c.addElement(new Paragraph(body, TEXT));
        return c;
    }

    private static PdfPCell cell(String s, boolean right) {
        PdfPCell c = new PdfPCell(new Phrase(s, TEXT));
        if (right) c.setHorizontalAlignment(Element.ALIGN_RIGHT);
        return c;
    }

    private static void total(PdfPTable t, String label, BigDecimal value) {
        t.addCell(new PdfPCell(new Phrase(label, TEXT)));
        PdfPCell v = new PdfPCell(new Phrase(rupees(value), TEXT));
        v.setHorizontalAlignment(Element.ALIGN_RIGHT);
        t.addCell(v);
    }

    private static String rupees(BigDecimal v) {
        java.text.NumberFormat f = java.text.NumberFormat.getNumberInstance(new java.util.Locale("en", "IN"));
        f.setMinimumFractionDigits(2);
        f.setMaximumFractionDigits(2);
        return "Rs " + f.format(v);
    }
}
