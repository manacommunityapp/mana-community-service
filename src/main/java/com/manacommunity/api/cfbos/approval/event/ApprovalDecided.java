package com.manacommunity.api.cfbos.approval.event;

import com.manacommunity.api.cfbos.shared.enums.ApprovalState;

/** The last step was approved, or a step was rejected. Listeners run in the approver's transaction. */
public record ApprovalDecided(Long requestId, String entityType, Long entityId, ApprovalState outcome) {
}
