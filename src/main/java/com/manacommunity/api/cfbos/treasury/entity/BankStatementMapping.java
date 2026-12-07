package com.manacommunity.api.cfbos.treasury.entity;

import jakarta.persistence.*;
import lombok.*;

/** The columns of the society's bank's CSV statement, remembered so the next upload needs no choosing. */
@Entity
@Table(name = "bank_statement_mapping")
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class BankStatementMapping {

    @Id
    @Column(name = "community_id")
    private Long communityId;

    @Column(name = "date_column", length = 80)
    private String dateColumn;

    @Column(name = "description_column", length = 80)
    private String descriptionColumn;

    @Column(name = "reference_column", length = 80)
    private String referenceColumn;

    @Column(name = "debit_column", length = 80)
    private String debitColumn;

    @Column(name = "credit_column", length = 80)
    private String creditColumn;

    @Column(name = "amount_column", length = 80)
    private String amountColumn;

    @Column(name = "date_format", length = 30)
    private String dateFormat;
}
