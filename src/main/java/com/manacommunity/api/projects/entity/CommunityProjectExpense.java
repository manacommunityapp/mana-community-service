package com.manacommunity.api.projects.entity;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** Money recorded as spent on a project. It is a record only and does not post to the accounts. */
@Entity
@Table(name = "cp_project_expense")
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class CommunityProjectExpense {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "project_id", nullable = false)
    private Long projectId;

    @Column(nullable = false, length = 300)
    private String description;

    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal amount;

    @Column(name = "expense_date", nullable = false)
    private LocalDate expenseDate;

    @Column(nullable = false, length = 30)
    private String category;

    @Column(name = "invoice_number", length = 60)
    private String invoiceNumber;

    @Column(name = "vendor_name", length = 160)
    private String vendorName;

    @Column(name = "approved_by", length = 160)
    private String approvedBy;

    @Column(name = "payment_mode", nullable = false, length = 10)
    private String paymentMode;

    @Column(name = "payment_ref", length = 80)
    private String paymentRef;

    @Column(name = "created_by")
    private Long createdBy;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;
}
