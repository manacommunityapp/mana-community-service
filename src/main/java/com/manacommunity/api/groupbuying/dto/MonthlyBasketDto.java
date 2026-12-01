package com.manacommunity.api.groupbuying.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MonthlyBasketDto {
    private String id;
    private String name;
    private String title;
    private String month;
    private String category;
    private String tagline;
    private String description;
    private String imageUrl;
    private List<Map<String, Object>> items;
    private BigDecimal mrpTotal;
    private BigDecimal groupPrice;
    private BigDecimal totalSavings;
    private Integer targetFamilies;
    private Integer committedFamilies;
    private Integer enrolledFamilies;
    private String status;
    private String deliveryDate;
    private String cutoffDate;
    private Boolean isSubscribed;
    private Integer savingsPct;
}
