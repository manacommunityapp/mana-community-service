package com.manacommunity.api.unit.service;

import com.manacommunity.api.model.Community;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.vendor.entity.VmsVendor;
import com.manacommunity.api.vendor.gst.*;
import com.manacommunity.api.vendor.gst.VendorGstInvoiceService.*;
import com.manacommunity.api.vendor.repository.VmsVendorRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@DisplayName("Vendor GST invoices")
class VendorGstInvoiceTest {

    static final String MH = "27AAPFU0939F1ZV";   // Maharashtra
    static final String KA = "29AAGCB7383J1Z4";   // Karnataka

    private final VmsVendorRepository vendors = mock(VmsVendorRepository.class);
    private final VendorGstProfileRepository profiles = mock(VendorGstProfileRepository.class);
    private final VendorSalesInvoiceRepository invoices = mock(VendorSalesInvoiceRepository.class);
    private final VendorGstInvoiceService service = new VendorGstInvoiceService(vendors, profiles, invoices);
    private final Community society = Community.builder().id(1L).build();
    private final AppUser owner = AppUser.builder().id(10L).fullName("Owner").community(society).build();
    private VendorGstProfile profile;

    @BeforeEach
    void setUp() {
        VmsVendor v = VmsVendor.builder().id(3L).businessName("Sri Ganesh Sweets").community(society).build();
        when(vendors.findByUserIdAndCommunityId(10L, 1L)).thenReturn(Optional.of(v));
        when(profiles.save(any())).thenAnswer(i -> i.getArgument(0));
        when(invoices.save(any())).thenAnswer(i -> { VendorSalesInvoice x = i.getArgument(0); if (x.getId() == null) x.setId(50L); return x; });
        var saved = service.saveProfile(owner, new ProfileRequest("Sri Ganesh Sweets LLP", MH.toLowerCase(), null, "Pune", "sgs"));
        assertThat(saved.stateName()).isEqualTo("Maharashtra");
        verify(profiles).save(argThat(p -> MH.equals(p.getGstin()) && "27".equals(p.getStateCode()) && "SGS".equals(p.getInvoicePrefix())));
        org.mockito.ArgumentCaptor<VendorGstProfile> c = org.mockito.ArgumentCaptor.forClass(VendorGstProfile.class);
        verify(profiles).save(c.capture());
        profile = c.getValue();
        when(profiles.lockForNumbering(3L)).thenReturn(Optional.of(profile));
    }

    @Test
    @DisplayName("GSTIN check digit, Indian amount in words, financial year")
    void rules() {
        assertThat(GstRules.validGstin(MH)).isTrue();
        assertThat(GstRules.validGstin(KA)).isTrue();
        assertThat(GstRules.validGstin("27AAPFU0939F1ZA")).isFalse();
        assertThat(GstRules.inWords(new BigDecimal("125050.50"))).isEqualTo("Rupees One Lakh Twenty Five Thousand Fifty and Fifty Paise Only");
        assertThat(GstRules.financialYear(java.time.LocalDate.of(2027, 3, 31))).isEqualTo("26-27");
        assertThat(GstRules.financialYear(java.time.LocalDate.of(2027, 4, 1))).isEqualTo("27-28");
    }

    @Test
    @DisplayName("Same-state sale splits GST into CGST and SGST, numbers run on, total is rounded")
    void intraState() {
        var inv = service.create(owner, new InvoiceRequest(null, "Asha Rao", null, "98480 22338", null, null, List.of(
                new LineRequest("Kaju katli", "1704", new BigDecimal("2"), "kg", new BigDecimal("899.50"), new BigDecimal("5")),
                new LineRequest("Gift box", "4819", new BigDecimal("1"), "nos", new BigDecimal("120"), new BigDecimal("18"))), null));
        assertThat(inv.invoiceNumber()).matches("SGS/\\d{2}-\\d{2}/0001");
        assertThat(inv.taxableTotal()).isEqualByComparingTo("1919.00");
        assertThat(inv.cgstTotal()).isEqualByComparingTo("55.78");   // 44.98 + 10.80 → 22.49 + 5.40 each side
        assertThat(inv.sgstTotal()).isEqualByComparingTo("55.77");
        assertThat(inv.igstTotal()).isEqualByComparingTo("0");
        assertThat(inv.grandTotal()).isEqualByComparingTo("2031.00");
        assertThat(inv.roundOff()).isEqualByComparingTo("0.45");
        assertThat(inv.buyerPhone()).isEqualTo("9848022338");
        assertThat(inv.b2b()).isFalse();

        var second = service.create(owner, new InvoiceRequest(null, "Ravi", null, null, null, null, List.of(
                new LineRequest("Laddu", null, BigDecimal.ONE, null, new BigDecimal("100"), BigDecimal.ZERO)), null));
        assertThat(second.invoiceNumber()).endsWith("/0002");
    }

    @Test
    @DisplayName("A business buyer in another state is charged IGST")
    void interState() {
        var inv = service.create(owner, new InvoiceRequest(null, "Bengaluru Caterers", KA, null, null, null, List.of(
                new LineRequest("Sweets", "1704", new BigDecimal("10"), "kg", new BigDecimal("500"), new BigDecimal("5"))), null));
        assertThat(inv.placeOfSupply()).isEqualTo("29");
        assertThat(inv.igstTotal()).isEqualByComparingTo("250.00");
        assertThat(inv.cgstTotal()).isEqualByComparingTo("0");
        assertThat(inv.b2b()).isTrue();
        org.mockito.ArgumentCaptor<VendorSalesInvoice> c = org.mockito.ArgumentCaptor.forClass(VendorSalesInvoice.class);
        verify(invoices).save(c.capture());
        when(invoices.findByIdAndVendorId(50L, 3L)).thenReturn(Optional.of(c.getValue()));
        byte[] pdf = service.pdf(owner, 50L);
        assertThat(new String(pdf, 0, 5)).isEqualTo("%PDF-");
    }

    @Test
    @DisplayName("Bad input is refused; a vendor without GSTIN cannot charge GST; non-vendors are refused")
    void refusals() {
        assertThatThrownBy(() -> service.create(owner, new InvoiceRequest(null, "X", "29AAGCB7383J1Z5", null, null, null, List.of(
                new LineRequest("A", null, BigDecimal.ONE, null, BigDecimal.TEN, BigDecimal.ZERO)), null))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.create(owner, new InvoiceRequest(null, "X", null, null, null, null, List.of(
                new LineRequest("A", "17", BigDecimal.ONE, null, BigDecimal.TEN, BigDecimal.ZERO)), null))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.create(owner, new InvoiceRequest(null, "X", null, null, null, null, List.of(
                new LineRequest("A", null, BigDecimal.ONE, null, BigDecimal.TEN, new BigDecimal("7"))), null))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.create(owner, new InvoiceRequest("2099-01-01", "X", null, null, null, null, List.of(
                new LineRequest("A", null, BigDecimal.ONE, null, BigDecimal.TEN, BigDecimal.ZERO)), null))).isInstanceOf(IllegalArgumentException.class);

        profile.setGstin(null);
        assertThatThrownBy(() -> service.create(owner, new InvoiceRequest(null, "X", null, null, null, null, List.of(
                new LineRequest("A", null, BigDecimal.ONE, null, BigDecimal.TEN, new BigDecimal("5"))), null))).isInstanceOf(IllegalArgumentException.class);
        var bill = service.create(owner, new InvoiceRequest(null, "X", null, null, null, null, List.of(
                new LineRequest("A", null, BigDecimal.ONE, null, BigDecimal.TEN, BigDecimal.ZERO)), null));
        assertThat(bill.documentType()).isEqualTo(VendorSalesInvoice.BILL_OF_SUPPLY);

        AppUser stranger = AppUser.builder().id(99L).community(society).build();
        assertThatThrownBy(() -> service.list(stranger, null)).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("Cancelled invoices keep their number but leave the month's totals")
    void cancelAndSummary() {
        var a = service.create(owner, new InvoiceRequest(null, "A", KA, null, null, null, List.of(
                new LineRequest("S", null, BigDecimal.ONE, null, new BigDecimal("1000"), new BigDecimal("18"))), null));
        org.mockito.ArgumentCaptor<VendorSalesInvoice> c = org.mockito.ArgumentCaptor.forClass(VendorSalesInvoice.class);
        verify(invoices, atLeastOnce()).save(c.capture());
        VendorSalesInvoice saved = c.getValue();
        when(invoices.findByIdAndVendorId(50L, 3L)).thenReturn(Optional.of(saved));
        when(invoices.findByVendorIdAndInvoiceDateBetweenOrderByInvoiceDateDescIdDesc(eq(3L), any(), any())).thenReturn(List.of(saved));

        var sum = service.summary(owner, null);
        assertThat(sum.b2bTaxable()).isEqualByComparingTo("1000.00");
        assertThat(sum.igst()).isEqualByComparingTo("180.00");
        assertThat(sum.byRate()).hasSize(1);

        assertThatThrownBy(() -> service.cancel(owner, 50L, " ")).isInstanceOf(IllegalArgumentException.class);
        service.cancel(owner, 50L, "Wrong customer");
        assertThat(service.summary(owner, null).invoices()).isZero();
        assertThat(service.get(owner, 50L).invoiceNumber()).isEqualTo(a.invoiceNumber());
        assertThatThrownBy(() -> service.markPaid(owner, 50L)).isInstanceOf(IllegalStateException.class);
    }

    private static <T> T argThat(org.mockito.ArgumentMatcher<T> m) { return org.mockito.ArgumentMatchers.argThat(m); }
    private static <T> T eq(T v) { return org.mockito.ArgumentMatchers.eq(v); }
}
