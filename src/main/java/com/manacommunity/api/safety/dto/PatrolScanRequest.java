package com.manacommunity.api.safety.dto;

import lombok.Data;

@Data
public class PatrolScanRequest {

    /** Either the checkpoint's id or the code read from its QR or NFC tag. */
    private Long checkpointId;

    private String tagCode;

    private Long shiftId;
    private String notes;
}
