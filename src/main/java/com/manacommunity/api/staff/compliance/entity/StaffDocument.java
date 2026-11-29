package com.manacommunity.api.staff.compliance.entity;

import com.manacommunity.api.staff.enums.StaffDocumentType;
import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "staff_document")
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class StaffDocument {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long staffId;

    private Long communityId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private StaffDocumentType documentType;

    private LocalDate issuedDate;
    private LocalDate expiryDate;
    private Long verifiedBy;
    private LocalDateTime verifiedAt;

    @Column(length = 500)
    private String documentUrl;

    @Column(length = 20)
    @Builder.Default
    private String status = "ACTIVE";

    @Builder.Default
    private LocalDateTime uploadedAt = LocalDateTime.now();

    private boolean expiryAlertSent30d;
    private boolean expiryAlertSent7d;
}
