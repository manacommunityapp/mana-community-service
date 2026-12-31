package com.manacommunity.api.fresh.catalog.dto;

import com.manacommunity.api.fresh.catalog.model.FreshProductAllergen.Severity;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data @Builder
@NoArgsConstructor
@AllArgsConstructor
public class FreshProductAllergenDto {
    private Long id;
    private String allergenName;
    private Severity severity;
}