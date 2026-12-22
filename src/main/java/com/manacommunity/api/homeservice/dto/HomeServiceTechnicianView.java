package com.manacommunity.api.homeservice.dto;

import com.manacommunity.api.homeservice.model.enums.HomeServiceVerificationStatus;

/**
 * A technician as an admin sees them.
 *
 * @param accountName whose login gets this technician's jobs; null until one is linked
 */
public record HomeServiceTechnicianView(
        String id, String displayName, String phone, String category,
        HomeServiceVerificationStatus verificationStatus, boolean active, String accountName) {}
