package com.manacommunity.api.finance.posting;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** The accounts a society has chosen for posting its cash box and deposit registers. */
@Entity
@Table(name = "finance_posting_accounts")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PostingAccounts {

    @Id
    @Column(name = "community_id")
    private Long communityId;

    @Column(nullable = false)
    private boolean enabled;

    /** Records dated before this are taken to be in the opening balances already and are not posted. */
    @Column(name = "posts_from")
    private LocalDate postsFrom;

    @Column(name = "bank_code", length = 20)
    private String bankCode;

    @Column(name = "petty_cash_code", length = 20)
    private String pettyCashCode;

    @Column(name = "petty_expense_code", length = 20)
    private String pettyExpenseCode;

    @Column(name = "deposits_held_code", length = 20)
    private String depositsHeldCode;

    @Column(name = "deposit_income_code", length = 20)
    private String depositIncomeCode;

    @Column(name = "fixed_deposit_code", length = 20)
    private String fixedDepositCode;

    @Column(name = "interest_income_code", length = 20)
    private String interestIncomeCode;

    @Column(name = "updated_by", length = 150)
    private String updatedBy;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
