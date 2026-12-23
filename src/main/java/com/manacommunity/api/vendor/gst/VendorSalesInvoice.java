package com.manacommunity.api.vendor.gst;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "vendor_sales_invoice",
        uniqueConstraints = @UniqueConstraint(columnNames = {"vendor_id", "financial_year", "invoice_number"}))
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class VendorSalesInvoice {
    /** TAX_INVOICE when the vendor has a GSTIN; BILL_OF_SUPPLY (no GST) otherwise. */
    public static final String TAX_INVOICE = "TAX_INVOICE";
    public static final String BILL_OF_SUPPLY = "BILL_OF_SUPPLY";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "vendor_id", nullable = false)
    private Long vendorId;

    @Column(name = "community_id")
    private Long communityId;

    @Column(name = "invoice_number", nullable = false, length = 16)
    private String invoiceNumber;

    @Column(name = "financial_year", nullable = false, length = 5)
    private String financialYear;

    @Column(name = "invoice_date", nullable = false)
    private LocalDate invoiceDate;

    @Column(name = "document_type", nullable = false, length = 20)
    private String documentType;

    @Column(name = "supplier_name", nullable = false, length = 150)
    private String supplierName;

    @Column(name = "supplier_gstin", length = 15)
    private String supplierGstin;

    @Column(name = "supplier_state", nullable = false, length = 2)
    private String supplierState;

    @Column(name = "supplier_address", length = 400)
    private String supplierAddress;

    @Column(name = "buyer_name", nullable = false, length = 150)
    private String buyerName;

    @Column(name = "buyer_gstin", length = 15)
    private String buyerGstin;

    @Column(name = "buyer_phone", length = 15)
    private String buyerPhone;

    @Column(name = "buyer_address", length = 400)
    private String buyerAddress;

    @Column(name = "place_of_supply", nullable = false, length = 2)
    private String placeOfSupply;

    @Column(name = "taxable_total", nullable = false, precision = 14, scale = 2)
    private BigDecimal taxableTotal;

    @Column(name = "cgst_total", nullable = false, precision = 14, scale = 2)
    private BigDecimal cgstTotal;

    @Column(name = "sgst_total", nullable = false, precision = 14, scale = 2)
    private BigDecimal sgstTotal;

    @Column(name = "igst_total", nullable = false, precision = 14, scale = 2)
    private BigDecimal igstTotal;

    @Column(name = "round_off", nullable = false, precision = 6, scale = 2)
    private BigDecimal roundOff;

    @Column(name = "grand_total", nullable = false, precision = 14, scale = 2)
    private BigDecimal grandTotal;

    @Column(nullable = false, length = 20)
    @Builder.Default
    private String status = "ISSUED";

    @Column(name = "paid_at")
    private LocalDateTime paidAt;

    @Column(name = "cancel_reason", length = 300)
    private String cancelReason;

    @Column(length = 500)
    private String notes;

    @Column(name = "created_at", nullable = false)
    @Builder.Default
    private LocalDateTime createdAt = LocalDateTime.now();

    @OneToMany(mappedBy = "invoice", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    @OrderBy("id ASC")
    @Builder.Default
    private List<VendorSalesInvoiceLine> lines = new ArrayList<>();
}
