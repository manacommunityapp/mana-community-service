package com.manacommunity.api.fresh.fulfilment.dto;

import com.manacommunity.api.fresh.fulfilment.model.FulfilmentGroupStatus;

import java.math.BigDecimal;
import java.time.LocalDate;

/** What a vendor's delivery staff need at the door. Never includes the customer's handover code. */
public record VendorDeliveryDto(
        Long groupId, Long orderId, String orderNumber, String vendorName,
        String customerName, String address, String slot, LocalDate deliveryDate,
        String instructions, String items, BigDecimal cashToCollect,
        FulfilmentGroupStatus status, boolean handoverLocked) {}
