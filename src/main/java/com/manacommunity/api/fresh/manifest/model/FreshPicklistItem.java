package com.manacommunity.api.fresh.manifest.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;

@Entity
@Table(name = "fresh_picklist_item",
        indexes = @Index(name = "idx_fpli_picklist", columnList = "picklist_id"))
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FreshPicklistItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "picklist_id", nullable = false)
    private FreshVendorPicklist picklist;

    @Column(name = "vendor_product_id", nullable = false)
    private Long vendorProductId;

    @Column(name = "required_qty", nullable = false, precision = 10, scale = 3)
    private BigDecimal requiredQty;

    @Column(name = "packed_qty", precision = 10, scale = 3)
    @Builder.Default
    private BigDecimal packedQty = BigDecimal.ZERO;

    @Column(name = "unit_of_measure", nullable = false, length = 20)
    @Builder.Default
    private String unitOfMeasure = "KG";
}
