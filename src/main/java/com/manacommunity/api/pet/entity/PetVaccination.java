package com.manacommunity.api.pet.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** One vaccination given to a pet, and when the next is due. */
@Entity
@Table(name = "pet_vaccination", schema = "manacommunity")
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class PetVaccination {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "pet_id", nullable = false)
    private Long petId;

    @Column(name = "community_id", nullable = false)
    private Long communityId;

    @Column(name = "vaccine_name", nullable = false, length = 100)
    private String vaccineName;

    @Column(name = "given_on", nullable = false)
    private LocalDate givenOn;

    @Column(name = "next_due_on")
    private LocalDate nextDueOn;

    @Column(name = "vet_name", length = 120)
    private String vetName;

    @Column(name = "certificate_url", length = 500)
    private String certificateUrl;

    @Column(name = "recorded_by", length = 150)
    private String recordedBy;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;
}
