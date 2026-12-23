package com.manacommunity.api.vendor.gst;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "vendor_gst_profile")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class VendorGstProfile {
    @Id
    @Column(name = "vendor_id")
    private Long vendorId;

    @Column(name = "legal_name", nullable = false, length = 150)
    private String legalName;

    @Column(length = 15)
    private String gstin;

    @Column(name = "state_code", nullable = false, length = 2)
    private String stateCode;

    @Column(length = 400)
    private String address;

    @Column(name = "invoice_prefix", nullable = false, length = 4)
    @Builder.Default
    private String invoicePrefix = "INV";

    @Column(name = "counter_fy", length = 5)
    private String counterFy;

    @Column(name = "counter_last", nullable = false)
    @Builder.Default
    private int counterLast = 0;

    @Column(name = "updated_at", nullable = false)
    @Builder.Default
    private LocalDateTime updatedAt = LocalDateTime.now();
}
