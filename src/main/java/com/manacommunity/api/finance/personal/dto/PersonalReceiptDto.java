package com.manacommunity.api.finance.personal.dto;

import lombok.*;
import java.math.BigDecimal;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PersonalReceiptDto {
    private String id;
    private String transactionId;
    private String name;
    private String imageUrl;
    private BigDecimal amount;
    private String date;
    private String createdAt;
}
