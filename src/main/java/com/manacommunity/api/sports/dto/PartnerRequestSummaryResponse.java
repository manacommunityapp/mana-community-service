package com.manacommunity.api.sports.dto;

import lombok.Builder;
import lombok.Data;

/**
 * Per-event counts of partner-pool requests.
 *
 * <p>The analytics dashboard uses {@code pendingRequests} to add "asks awaiting
 * an answer" on top of the partner status carried by the registrations, so
 * pending pool requests show up in the Awaiting confirmation tile.</p>
 */
@Data
@Builder
public class PartnerRequestSummaryResponse {
    private Long eventId;
    private long pendingRequests;
    private long acceptedRequests;
    private long declinedRequests;
    private long cancelledRequests;
    private long expiredRequests;
    private long totalRequests;
}
