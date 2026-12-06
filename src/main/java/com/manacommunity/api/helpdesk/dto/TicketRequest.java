package com.manacommunity.api.helpdesk.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.*;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TicketRequest {
    @NotBlank(message = "Subject is required")
    @Size(max = 200)
    private String subject;

    @NotBlank(message = "Description is required")
    @Size(max = 10000)
    private String description;

    @Pattern(regexp = "(?i)GENERAL|PLUMBING|ELECTRICAL|CARPENTRY|SECURITY|PARKING|NOISE|CLEANLINESS|ELEVATOR|OTHER")
    private String category;
    @Pattern(regexp = "(?i)LOW|MEDIUM|HIGH|CRITICAL")
    private String priority;
    @Size(max = 4000)
    private String attachments;

    @Size(max = 120)
    private String preferredTimeSlot;

    @Size(max = 120)
    private String locationArea;

    @Size(max = 80)
    private String subCategory;

    /** One of the society's own categories; it sets the built-in category and department. */
    private Long categoryId;
}
