package com.manacommunity.api.cfbos.approval.dto;

/**
 * How far a request has got, for the person looking at it.
 *
 * @param waitingForRole  the role that decides the current step; empty once the request is decided
 * @param mayDecide       whether this person may decide the current step
 * @param rejectionReason why it was rejected; empty unless it was
 */
public record ApprovalProgress(int step, int totalSteps, String waitingForRole, boolean mayDecide, String rejectionReason) {
}
