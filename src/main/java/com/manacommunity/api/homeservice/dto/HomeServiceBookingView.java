package com.manacommunity.api.homeservice.dto;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.manacommunity.api.homeservice.model.entity.HomeServiceBookingEntity;

/**
 * A booking as one person may see it.
 *
 * @param completionOtp the PIN that closes the job; only for the resident, while the job is open
 * @param phone         the technician's number; only for the resident, once the job is accepted
 */
public record HomeServiceBookingView(
        @JsonUnwrapped HomeServiceBookingEntity booking,
        String providerName,
        String phone,
        String completionOtp) {}
