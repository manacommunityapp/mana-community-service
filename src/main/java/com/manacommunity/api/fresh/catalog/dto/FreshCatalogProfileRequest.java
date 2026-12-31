package com.manacommunity.api.fresh.catalog.dto;

import com.manacommunity.api.fresh.vendor.model.FreshVendorCapabilityType;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.math.BigDecimal;

@Data @Builder
@NoArgsConstructor
@AllArgsConstructor
public class FreshCatalogProfileRequest {
    private Long vendorProductId;
    private FreshVendorCapabilityType capabilityType;
    private Integer shelfLifeHours;
    private String storageInstruction;
    private String originState;
    private String originDistrict;
    private Boolean isOrganic;
    private String organicCertNumber;
    private Boolean isPesticideFree;
    private Boolean isAntibioticFree;
    private Boolean isHormoneFree;
    private BigDecimal minOrderQty;
    private BigDecimal maxOrderQty;
    private String orderUnit;
    private com.manacommunity.api.fresh.catalog.model.FreshCategory freshCategory;
    private com.manacommunity.api.fresh.catalog.model.FreshPricingMode pricingMode;
    private java.time.Instant expiryAt;
    private String cutType;
    private Integer weightVarianceGrams;
    private java.time.LocalDate slaughterDate;
    private Boolean isFreshNeverFrozen;
    private String gradeType;
    private String sourcing;
    private String cutStyle;
    private java.time.Instant preparedAt;
    private Integer useByHours;
    private Integer fermentationHours;
    private Integer bestBeforeHours;
    private com.manacommunity.api.fresh.catalog.model.BusinessModel businessModel;
}