package com.manacommunity.api.groupbuying.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FestivalCampaignDto {
    private String id;
    private String name;
    private String tagline;
    private String bannerImage;
    private String festivalDate;
    private Integer daysRemaining;
    private List<Map<String, Object>> categories;
}
