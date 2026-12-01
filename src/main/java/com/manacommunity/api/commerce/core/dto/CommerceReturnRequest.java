package com.manacommunity.api.commerce.core.dto;

import lombok.Data;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

@Data
public class CommerceReturnRequest {
    @NotBlank @Size(max = 40)
    private String orderNumber;
    @Pattern(regexp = "(?i)RETURN|EXCHANGE")
    private String returnType;  // RETURN or EXCHANGE
    @NotBlank @Size(max = 100)
    private String reason;
    @Size(max = 4000)
    private String description;
    @Size(max = 20000)
    private String itemsJson;
    @DecimalMin(value = "0.00") @Digits(integer = 10, fraction = 2)
    private BigDecimal refundAmount;
}
