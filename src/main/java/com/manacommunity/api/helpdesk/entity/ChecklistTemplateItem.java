package com.manacommunity.api.helpdesk.entity;

import jakarta.persistence.*;
import lombok.*;

/** One line item inside a ChecklistTemplate. */
@Entity
@Table(name = "helpdesk_checklist_template_item")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ChecklistTemplateItem {

    public enum ResponseType { OK_FAIL, YES_NO, TEXT, NUMERIC }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "template_id", nullable = false)
    private ChecklistTemplate template;

    @Column(nullable = false, length = 500)
    private String question;

    @Enumerated(EnumType.STRING)
    @Column(name = "response_type", nullable = false, length = 20)
    @Builder.Default
    private ResponseType responseType = ResponseType.OK_FAIL;

    @Column(name = "is_mandatory", nullable = false)
    @Builder.Default
    private Boolean isMandatory = true;

    @Column(name = "sort_order", nullable = false)
    @Builder.Default
    private Integer sortOrder = 0;
}
