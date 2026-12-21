package com.manacommunity.api.fresh.fulfilment.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class VerifyHandoverRequest {

    /** Either this or the QR token is needed. */
    private String otp;

    private String qrCodeToken;
}
