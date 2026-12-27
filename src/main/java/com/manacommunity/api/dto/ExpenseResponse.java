package com.manacommunity.api.dto;

import com.manacommunity.api.cfbos.approval.dto.ApprovalProgress;
import com.manacommunity.api.model.Expense;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * API view of an {@link Expense}. Exposes only presentation-safe fields
 * (the creator is flattened to their display name, no entity graph leaks).
 */
public record ExpenseResponse(
        Long id,
        String title,
        BigDecimal amount,
        String category,
        String description,
        String receiptFileName,
        String receiptUrl,
        String status,
        String createdBy,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        /** Whether the person asking may approve or reject it now. */
        boolean mayDecide,
        /** The approval steps it goes through; empty when it needs a single approval. */
        ApprovalProgress approval
) {
    public static ExpenseResponse from(Expense e, ApprovalProgress approval) {
        return new ExpenseResponse(
                e.getId(),
                e.getTitle(),
                e.getAmount(),
                e.getCategory(),
                e.getDescription(),
                e.getReceiptFileName(),
                e.getReceiptUrl(),
                e.getStatus(),
                e.getCreatedBy() != null ? e.getCreatedBy().getFullName() : null,
                e.getCreatedAt(),
                e.getUpdatedAt(),
                "PENDING".equalsIgnoreCase(e.getStatus()) && (approval == null || approval.mayDecide()),
                approval
        );
    }
}
