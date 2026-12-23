package com.manacommunity.api.vendor.gst;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;

@Entity
@Table(name = "vendor_sales_invoice_line")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class VendorSalesInvoiceLine {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "invoice_id", nullable = false)
    private VendorSalesInvoice invoice;

    @Column(nullable = false, length = 200)
    private String description;

    @Column(name = "hsn_sac", length = 8)
    private String hsnSac;

    @Column(nullable = false, precision = 12, scale = 3)
    private BigDecimal quantity;

    @Column(length = 10)
    private String unit;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal rate;

    @Column(name = "taxable_value", nullable = false, precision = 14, scale = 2)
    private BigDecimal taxableValue;

    @Column(name = "gst_rate", nullable = false, precision = 5, scale = 2)
    private BigDecimal gstRate;

    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal cgst;

    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal sgst;

    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal igst;
}
