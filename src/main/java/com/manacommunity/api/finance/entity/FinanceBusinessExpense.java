package com.manacommunity.api.finance.entity;

import com.manacommunity.api.model.common.BaseAuditEntity;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** Business expense / bill (Expense → Business Expenses menu). Standalone table. */
@Entity
@Table(name = "finance_business_expense")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FinanceBusinessExpense extends BaseAuditEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "community_id")
    private Long communityId;

    /** Human-readable code, e.g. EXP/001. */
    @Column(length = 24)
    private String code;

    /** Paid / Unpaid / Partial, or whether its approval is pending or was refused. */
    @Column(length = 30)
    private String status;

    /** The approval it goes through; empty when the society had set no approval steps. */
    @Column(name = "approval_request_id")
    private Long approvalRequestId;

    /** The status it takes when it is approved. */
    @Column(name = "status_once_approved", length = 30)
    private String statusOnceApproved;

    @Column(name = "vendor_id")
    private Long vendorId;

    /** The payee (vendor / "paid from" account). */
    @Column(name = "vendor_name", length = 160)
    private String vendorName;

    @Column(name = "doc_date", nullable = false)
    private LocalDate docDate;

    @Column(name = "due_date")
    private LocalDate dueDate;

    @Column(columnDefinition = "text")
    private String notes;

    @Column(columnDefinition = "text")
    private String terms;

    @Column(name = "tax_inclusive", nullable = false)
    @Builder.Default
    private boolean taxInclusive = false;

    @Column(length = 8)
    private String currency;

    @Column(precision = 14, scale = 2) private BigDecimal subtotal;
    @Column(precision = 14, scale = 2) private BigDecimal discount;
    @Column(precision = 14, scale = 2) private BigDecimal tax;
    @Column(name = "other_charges", precision = 14, scale = 2) private BigDecimal otherCharges;
    @Column(name = "grand_total", precision = 14, scale = 2) private BigDecimal grandTotal;

    @ElementCollection
    @CollectionTable(name = "finance_business_expense_line", joinColumns = @JoinColumn(name = "business_expense_id"))
    @Builder.Default
    private List<FinanceLineItem> lines = new ArrayList<>();

}
