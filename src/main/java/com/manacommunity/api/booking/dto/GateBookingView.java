package com.manacommunity.api.booking.dto;

import lombok.Builder;
import lombok.Data;

/** A booking as the gate sees it: who is coming, to what, when, and whether they may go in. */
@Data
@Builder
public class GateBookingView {
    private Long id;
    private String bookingNumber;
    private String resourceName;
    private String bookedBy;
    private String flatNumber;
    private String date;
    private String startTime;
    private String endTime;
    private Integer guests;
    private String status;
    private String paymentStatus;
    private boolean mayEnter;
    /** Why not, when they may not enter yet. */
    private String holdReason;
}
