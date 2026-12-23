package com.manacommunity.api.finance.split;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "split_bill")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SplitBill {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "community_id")
    private Long communityId;

    @Column(name = "created_by", nullable = false)
    private Long createdBy;

    @Column(name = "creator_name", nullable = false, length = 150)
    private String creatorName;

    @Column(nullable = false, length = 150)
    private String title;

    @Column(length = 500)
    private String description;

    @Column(name = "total_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal totalAmount;

    @Column(name = "split_type", nullable = false, length = 20)
    private String splitType;

    @Column(nullable = false, length = 20)
    private String category;

    @Column(name = "payee_vpa", length = 100)
    private String payeeVpa;

    @Column(name = "created_at", nullable = false)
    @Builder.Default
    private LocalDateTime createdAt = LocalDateTime.now();

    @OneToMany(mappedBy = "split", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    @OrderBy("id ASC")
    @Builder.Default
    private List<SplitBillMember> members = new ArrayList<>();
}
