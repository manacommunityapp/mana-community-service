package com.manacommunity.api.payment.dto;

import lombok.Data;
import java.math.BigDecimal;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

@Data
public class SetupMandateRequest {
    @NotBlank
    @Size(max = 100)
    private String bankName;

    @NotBlank
    @Pattern(regexp = "[0-9]{6,34}")
    private String accountNumber;

    @NotBlank
    @Pattern(regexp = "[A-Za-z]{4}0[A-Za-z0-9]{6}")
    private String ifsc;

    @NotBlank
    @Size(max = 120)
    private String accountHolderName;

    @NotNull
    @DecimalMin(value = "0.01")
    @Digits(integer = 10, fraction = 2)
    private BigDecimal monthlyAmount;
}
