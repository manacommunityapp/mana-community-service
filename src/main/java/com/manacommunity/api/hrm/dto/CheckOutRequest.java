package com.manacommunity.api.hrm.dto;

import lombok.Data;

@Data
public class CheckOutRequest {
    private Double latitude;
    private Double longitude;
    private String deviceId;
    private String source;

    /** Media id of the selfie taken for this punch. Required when source is SELFIE. */
    private String selfieMediaId;
}
