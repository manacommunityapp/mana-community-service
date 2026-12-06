package com.manacommunity.api.booking.dto;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;

@Data
public class ResourceBookingRequest {

    @NotNull
    private Long resourceId;

    @NotNull
    private String bookingDate;

    @NotNull
    private String startTime;

    @NotNull
    private String endTime;

    private String endDate;
    private String purpose;
    private Integer numberOfGuests;
    private List<Long> equipmentIds;
    private String couponCode;
    /** The resident has read and accepted the amenity's terms. */
    private Boolean acceptedTerms;
    /** Hold a paid booking now and pay before the deadline the amenity allows. */
    private Boolean payLater;

    private Boolean isRecurring;
    /** DAILY, WEEKLY, BIWEEKLY, MONTHLY */
    private String recurringPattern;
    private Integer recurrenceCount;
    private String recurrenceEndDate;
}
