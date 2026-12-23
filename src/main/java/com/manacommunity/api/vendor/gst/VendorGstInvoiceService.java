package com.manacommunity.api.vendor.gst;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.vendor.entity.VmsVendor;
import com.manacommunity.api.vendor.repository.VmsVendorRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.*;

/**
 * GST sales invoices a vendor issues to its own customers. Numbers run per vendor per financial year
 * (PREFIX/26-27/0001). Same-state supplies carry CGST + SGST, other states IGST; a vendor without a
 * GSTIN issues a Bill of Supply with no GST.
 */
@Service
@RequiredArgsConstructor
public class VendorGstInvoiceService {

    static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final BigDecimal HUNDRED = new BigDecimal("100");

    private final VmsVendorRepository vendors;
    private final VendorGstProfileRepository profiles;
    private final VendorSalesInvoiceRepository invoices;

    // ── views and requests ──

    public record ProfileView(boolean saved, String legalName, String gstin, String stateCode, String stateName,
                              String address, String invoicePrefix, boolean gstRegistered) {}

    public record ProfileRequest(String legalName, String gstin, String stateCode, String address, String invoicePrefix) {}

    public record LineRequest(String description, String hsnSac, BigDecimal quantity, String unit, BigDecimal rate, BigDecimal gstRate) {}

    public record InvoiceRequest(String invoiceDate, String buyerName, String buyerGstin, String buyerPhone, String buyerAddress,
                                 String placeOfSupply, List<LineRequest> lines, String notes) {}

    public record LineView(String description, String hsnSac, BigDecimal quantity, String unit, BigDecimal rate,
                           BigDecimal taxableValue, BigDecimal gstRate, BigDecimal cgst, BigDecimal sgst, BigDecimal igst) {}

    public record InvoiceView(Long id, String invoiceNumber, LocalDate invoiceDate, String documentType, String buyerName,
                              String buyerGstin, String buyerPhone, String placeOfSupply, String placeOfSupplyName, boolean b2b,
                              BigDecimal taxableTotal, BigDecimal cgstTotal, BigDecimal sgstTotal, BigDecimal igstTotal,
                              BigDecimal roundOff, BigDecimal grandTotal, String amountInWords, String status,
                              LocalDateTime paidAt, String cancelReason, String notes, List<LineView> lines) {}

    public record RateRow(BigDecimal gstRate, BigDecimal taxable, BigDecimal cgst, BigDecimal sgst, BigDecimal igst) {}

    public record Summary(String month, int invoices, int cancelled, BigDecimal b2bTaxable, BigDecimal b2cTaxable,
                          BigDecimal cgst, BigDecimal sgst, BigDecimal igst, BigDecimal invoiceValue, List<RateRow> byRate) {}

    // ── vendor and profile ──

    VmsVendor vendorOf(AppUser user) {
        Long community = user.getCommunity() == null ? null : user.getCommunity().getId();
        return vendors.findByUserIdAndCommunityId(user.getId(), community)
                .orElseThrow(() -> new AccessDeniedException("Only a registered vendor can issue invoices."));
    }

    @Transactional(readOnly = true)
    public ProfileView profile(AppUser user) {
        VmsVendor v = vendorOf(user);
        return profiles.findById(v.getId()).map(p -> view(p, true)).orElseGet(() -> {
            String gstin = GstRules.validGstin(v.getGstNumber()) ? v.getGstNumber().trim().toUpperCase() : null;
            return new ProfileView(false, v.getBusinessName(), gstin, gstin == null ? null : gstin.substring(0, 2),
                    gstin == null ? null : GstRules.STATES.get(gstin.substring(0, 2)), null, "INV", gstin != null);
        });
    }

    private static ProfileView view(VendorGstProfile p, boolean saved) {
        return new ProfileView(saved, p.getLegalName(), p.getGstin(), p.getStateCode(), GstRules.STATES.get(p.getStateCode()),
                p.getAddress(), p.getInvoicePrefix(), p.getGstin() != null);
    }

    @Transactional
    public ProfileView saveProfile(AppUser user, ProfileRequest req) {
        VmsVendor v = vendorOf(user);
        if (req == null) throw new IllegalArgumentException("Enter your business details.");
        String name = trim(req.legalName());
        if (name == null || name.length() > 150) throw new IllegalArgumentException("Enter your business's legal name.");
        String gstin = trim(req.gstin()) == null ? null : req.gstin().trim().toUpperCase(Locale.ROOT);
        String state = trim(req.stateCode());
        if (gstin != null) {
            if (!GstRules.validGstin(gstin)) throw new IllegalArgumentException("That GSTIN is not valid. Check all 15 characters.");
            if (state != null && !state.equals(gstin.substring(0, 2))) {
                throw new IllegalArgumentException("Your state must match the first two digits of your GSTIN.");
            }
            state = gstin.substring(0, 2);
        }
        if (state == null || !GstRules.STATES.containsKey(state)) throw new IllegalArgumentException("Choose your state.");
        String prefix = trim(req.invoicePrefix()) == null ? "INV" : req.invoicePrefix().trim().toUpperCase(Locale.ROOT);
        if (!prefix.matches("^[A-Z0-9]{1,4}$")) throw new IllegalArgumentException("The invoice prefix is 1 to 4 letters or digits.");
        String address = trim(req.address());
        if (address != null && address.length() > 400) throw new IllegalArgumentException("Keep the address under 400 characters.");

        VendorGstProfile p = profiles.findById(v.getId()).orElseGet(() -> VendorGstProfile.builder().vendorId(v.getId()).build());
        p.setLegalName(name);
        p.setGstin(gstin);
        p.setStateCode(state);
        p.setAddress(address);
        p.setInvoicePrefix(prefix);
        p.setUpdatedAt(LocalDateTime.now());
        return view(profiles.save(p), true);
    }

    // ── invoices ──

    @Transactional
    public InvoiceView create(AppUser user, InvoiceRequest req) {
        VmsVendor v = vendorOf(user);
        if (req == null) throw new IllegalArgumentException("Enter the invoice details.");
        VendorGstProfile p = profiles.lockForNumbering(v.getId())
                .orElseThrow(() -> new IllegalStateException("Set up your GST details before issuing invoices."));
        boolean registered = p.getGstin() != null;

        LocalDate today = LocalDate.now(IST);
        LocalDate date;
        try {
            date = trim(req.invoiceDate()) == null ? today : LocalDate.parse(req.invoiceDate().trim());
        } catch (Exception e) {
            throw new IllegalArgumentException("Enter a valid invoice date.");
        }
        if (date.isAfter(today)) throw new IllegalArgumentException("The invoice date cannot be in the future.");
        String fy = GstRules.financialYear(date);
        if (!fy.equals(GstRules.financialYear(today))) {
            throw new IllegalArgumentException("Invoices can be dated only within the current financial year.");
        }

        String buyer = trim(req.buyerName());
        if (buyer == null || buyer.length() > 150) throw new IllegalArgumentException("Enter the customer's name.");
        String buyerGstin = trim(req.buyerGstin()) == null ? null : req.buyerGstin().trim().toUpperCase(Locale.ROOT);
        if (buyerGstin != null && !GstRules.validGstin(buyerGstin)) throw new IllegalArgumentException("The customer's GSTIN is not valid.");
        String phone = trim(req.buyerPhone()) == null ? null : req.buyerPhone().replaceAll("[^0-9]", "");
        if (phone != null && (phone.length() < 10 || phone.length() > 15)) throw new IllegalArgumentException("Enter a valid phone number.");
        String pos = trim(req.placeOfSupply());
        if (pos == null) pos = buyerGstin != null ? buyerGstin.substring(0, 2) : p.getStateCode();
        if (!GstRules.STATES.containsKey(pos)) throw new IllegalArgumentException("Choose a valid place of supply.");
        boolean intra = pos.equals(p.getStateCode());

        List<LineRequest> in = req.lines() == null ? List.of() : req.lines();
        if (in.isEmpty() || in.size() > 100) throw new IllegalArgumentException("Add 1 to 100 items.");

        VendorSalesInvoice inv = VendorSalesInvoice.builder()
                .vendorId(v.getId()).communityId(v.getCommunity() == null ? null : v.getCommunity().getId())
                .financialYear(fy).invoiceDate(date)
                .documentType(registered ? VendorSalesInvoice.TAX_INVOICE : VendorSalesInvoice.BILL_OF_SUPPLY)
                .supplierName(p.getLegalName()).supplierGstin(p.getGstin()).supplierState(p.getStateCode()).supplierAddress(p.getAddress())
                .buyerName(buyer).buyerGstin(buyerGstin).buyerPhone(phone).buyerAddress(trim(req.buyerAddress()))
                .placeOfSupply(pos).notes(trim(req.notes()))
                .build();

        BigDecimal taxable = BigDecimal.ZERO, cgst = BigDecimal.ZERO, sgst = BigDecimal.ZERO, igst = BigDecimal.ZERO;
        for (LineRequest l : in) {
            String desc = trim(l.description());
            if (desc == null || desc.length() > 200) throw new IllegalArgumentException("Every item needs a description.");
            if (!GstRules.validHsn(l.hsnSac())) throw new IllegalArgumentException("HSN/SAC codes are 4, 6 or 8 digits.");
            if (l.quantity() == null || l.quantity().signum() <= 0) throw new IllegalArgumentException("Every item needs a quantity.");
            if (l.rate() == null || l.rate().signum() < 0) throw new IllegalArgumentException("Every item needs a price.");
            BigDecimal rate = l.gstRate() == null ? BigDecimal.ZERO : l.gstRate().stripTrailingZeros();
            if (!ratesContain(rate)) throw new IllegalArgumentException("GST rate must be 0, 0.25, 3, 5, 12, 18 or 28%.");
            if (!registered && rate.signum() > 0) throw new IllegalArgumentException("Add your GSTIN before charging GST.");
            BigDecimal value = GstRules.money(l.quantity().multiply(l.rate()));
            BigDecimal tax = GstRules.money(value.multiply(rate).divide(HUNDRED, 4, RoundingMode.HALF_UP));
            BigDecimal c = intra ? tax.divide(BigDecimal.valueOf(2), 2, RoundingMode.HALF_UP) : BigDecimal.ZERO;
            BigDecimal s = intra ? tax.subtract(c) : BigDecimal.ZERO;
            BigDecimal i = intra ? BigDecimal.ZERO : tax;
            inv.getLines().add(VendorSalesInvoiceLine.builder().invoice(inv).description(desc)
                    .hsnSac(trim(l.hsnSac())).quantity(l.quantity().setScale(3, RoundingMode.HALF_UP))
                    .unit(trim(l.unit()) == null ? null : l.unit().trim().toUpperCase(Locale.ROOT))
                    .rate(GstRules.money(l.rate())).taxableValue(value).gstRate(rate.setScale(2, RoundingMode.HALF_UP))
                    .cgst(c).sgst(s).igst(i).build());
            taxable = taxable.add(value); cgst = cgst.add(c); sgst = sgst.add(s); igst = igst.add(i);
        }
        BigDecimal exact = taxable.add(cgst).add(sgst).add(igst);
        BigDecimal rounded = exact.setScale(0, RoundingMode.HALF_UP).setScale(2, RoundingMode.UNNECESSARY);
        inv.setTaxableTotal(taxable);
        inv.setCgstTotal(cgst);
        inv.setSgstTotal(sgst);
        inv.setIgstTotal(igst);
        inv.setRoundOff(rounded.subtract(exact));
        inv.setGrandTotal(rounded);

        if (!fy.equals(p.getCounterFy())) {
            p.setCounterFy(fy);
            p.setCounterLast(0);
        }
        p.setCounterLast(p.getCounterLast() + 1);
        inv.setInvoiceNumber(String.format("%s/%s/%04d", p.getInvoicePrefix(), fy, p.getCounterLast()));
        profiles.save(p);
        return view(invoices.save(inv));
    }

    private static boolean ratesContain(BigDecimal rate) {
        return GstRules.RATES.stream().anyMatch(r -> r.compareTo(rate) == 0);
    }

    @Transactional(readOnly = true)
    public List<InvoiceView> list(AppUser user, String month) {
        VmsVendor v = vendorOf(user);
        YearMonth ym = month(month);
        return invoices.findByVendorIdAndInvoiceDateBetweenOrderByInvoiceDateDescIdDesc(v.getId(), ym.atDay(1), ym.atEndOfMonth())
                .stream().map(this::view).toList();
    }

    @Transactional(readOnly = true)
    public InvoiceView get(AppUser user, Long id) {
        return view(owned(user, id));
    }

    @Transactional(readOnly = true)
    public byte[] pdf(AppUser user, Long id) {
        VendorSalesInvoice inv = owned(user, id);
        return GstInvoicePdf.render(view(inv), inv);
    }

    @Transactional
    public InvoiceView markPaid(AppUser user, Long id) {
        VendorSalesInvoice inv = owned(user, id);
        if ("CANCELLED".equals(inv.getStatus())) throw new IllegalStateException("A cancelled invoice cannot be paid.");
        if (!"PAID".equals(inv.getStatus())) {
            inv.setStatus("PAID");
            inv.setPaidAt(LocalDateTime.now());
        }
        return view(invoices.save(inv));
    }

    /** The number stays used (GST numbers must not be reused); the invoice drops out of the month's totals. */
    @Transactional
    public InvoiceView cancel(AppUser user, Long id, String reason) {
        VendorSalesInvoice inv = owned(user, id);
        String r = trim(reason);
        if (r == null || r.length() > 300) throw new IllegalArgumentException("Give a reason for cancelling.");
        if (!"CANCELLED".equals(inv.getStatus())) {
            inv.setStatus("CANCELLED");
            inv.setCancelReason(r);
        }
        return view(invoices.save(inv));
    }

    @Transactional(readOnly = true)
    public Summary summary(AppUser user, String month) {
        VmsVendor v = vendorOf(user);
        YearMonth ym = month(month);
        List<VendorSalesInvoice> all = invoices.findByVendorIdAndInvoiceDateBetweenOrderByInvoiceDateDescIdDesc(v.getId(), ym.atDay(1), ym.atEndOfMonth());
        BigDecimal b2b = BigDecimal.ZERO, b2c = BigDecimal.ZERO, c = BigDecimal.ZERO, s = BigDecimal.ZERO, i = BigDecimal.ZERO, total = BigDecimal.ZERO;
        Map<BigDecimal, BigDecimal[]> byRate = new TreeMap<>();
        int active = 0, cancelled = 0;
        for (VendorSalesInvoice inv : all) {
            if ("CANCELLED".equals(inv.getStatus())) { cancelled++; continue; }
            active++;
            if (inv.getBuyerGstin() != null) b2b = b2b.add(inv.getTaxableTotal()); else b2c = b2c.add(inv.getTaxableTotal());
            c = c.add(inv.getCgstTotal()); s = s.add(inv.getSgstTotal()); i = i.add(inv.getIgstTotal());
            total = total.add(inv.getGrandTotal());
            for (VendorSalesInvoiceLine l : inv.getLines()) {
                BigDecimal[] row = byRate.computeIfAbsent(l.getGstRate().stripTrailingZeros(),
                        k -> new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO});
                row[0] = row[0].add(l.getTaxableValue()); row[1] = row[1].add(l.getCgst());
                row[2] = row[2].add(l.getSgst()); row[3] = row[3].add(l.getIgst());
            }
        }
        List<RateRow> rows = byRate.entrySet().stream()
                .map(e -> new RateRow(e.getKey(), e.getValue()[0], e.getValue()[1], e.getValue()[2], e.getValue()[3])).toList();
        return new Summary(ym.toString(), active, cancelled, b2b, b2c, c, s, i, total, rows);
    }

    // ── helpers ──

    private VendorSalesInvoice owned(AppUser user, Long id) {
        VmsVendor v = vendorOf(user);
        return invoices.findByIdAndVendorId(id, v.getId()).orElseThrow(() -> new ResourceNotFoundException("Invoice", id));
    }

    private static YearMonth month(String m) {
        if (m == null || m.isBlank()) return YearMonth.now(IST);
        try {
            return YearMonth.parse(m.trim());
        } catch (Exception e) {
            throw new IllegalArgumentException("Give the month as YYYY-MM.");
        }
    }

    private static String trim(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    InvoiceView view(VendorSalesInvoice inv) {
        List<LineView> lines = inv.getLines().stream().map(l -> new LineView(l.getDescription(), l.getHsnSac(), l.getQuantity(),
                l.getUnit(), l.getRate(), l.getTaxableValue(), l.getGstRate(), l.getCgst(), l.getSgst(), l.getIgst())).toList();
        return new InvoiceView(inv.getId(), inv.getInvoiceNumber(), inv.getInvoiceDate(), inv.getDocumentType(), inv.getBuyerName(),
                inv.getBuyerGstin(), inv.getBuyerPhone(), inv.getPlaceOfSupply(), GstRules.STATES.get(inv.getPlaceOfSupply()),
                inv.getBuyerGstin() != null, inv.getTaxableTotal(), inv.getCgstTotal(), inv.getSgstTotal(), inv.getIgstTotal(),
                inv.getRoundOff(), inv.getGrandTotal(), GstRules.inWords(inv.getGrandTotal()), inv.getStatus(), inv.getPaidAt(),
                inv.getCancelReason(), inv.getNotes(), lines);
    }
}
