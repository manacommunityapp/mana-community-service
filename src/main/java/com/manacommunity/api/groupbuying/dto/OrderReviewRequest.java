package com.manacommunity.api.groupbuying.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderReviewRequest {
    @NotBlank
    private String orderId;
    @NotBlank
    private String dealId;
    private String residentName;
    @NotNull @Min(1) @Max(5)
    private Integer productRating;
    @NotNull @Min(1) @Max(5)
    private Integer deliveryRating;
    private String comment;
}
