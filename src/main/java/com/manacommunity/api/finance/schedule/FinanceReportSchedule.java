package com.manacommunity.api.finance.schedule;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** One report sent to one person, every week or every month. */
@Entity
@Table(name = "finance_report_schedule",
        uniqueConstraints = @UniqueConstraint(columnNames = {"community_id", "report", "recipient_id"}))
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FinanceReportSchedule {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @Column(nullable = false, length = 30)
    private String report;

    @Column(nullable = false, length = 10)
    private String frequency;

    @Column(name = "recipient_id", nullable = false)
    private Long recipientId;

    @Column(name = "next_send_on", nullable = false)
    private LocalDate nextSendOn;

    @Column(name = "last_sent_on")
    private LocalDate lastSentOn;

    /** Why the last attempt did not go out, if it did not. */
    @Column(length = 300)
    private String problem;

    @Column(name = "created_by", length = 150)
    private String createdBy;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;
}
