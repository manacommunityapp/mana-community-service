package com.manacommunity.api.vendor.dto;

import lombok.Builder;
import lombok.Data;
import org.springframework.data.domain.Page;

import java.math.BigDecimal;
import java.util.Set;

/**
 * Aggregated vendor ratings across the caller's community and ACTIVE federated communities
 * (VENDOR_RATINGS / FULL links).
 */
@Data
@Builder
public class FederatedVendorRatingsResponse {
    private Long vendorId;
    private String businessName;
    private Long vendorCommunityId;
    private Set<Long> includedCommunityIds;
    private BigDecimal aggregatedAverageRating;
    private long totalRatings;
    private Page<RatingResponse> ratings;
}
