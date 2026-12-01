package com.manacommunity.api.groupbuying.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class BuyAgainItemDto {
    private String id;
    private String dealId;
    private String title;
    private String productName;
    private String category;
    private String imageUrl;
    private Long lastBoughtDaysAgo;
    private String lastPurchasedAt;
    private BigDecimal lastPrice;
    private BigDecimal currentPrice;
    private BigDecimal currentDealPrice;
    private BigDecimal groupBuyPrice;
    private BigDecimal savings;
    private Boolean isAvailable;
    private Boolean activeGroupBuyAvailable;
}
