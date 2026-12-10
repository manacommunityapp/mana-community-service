package com.manacommunity.api.offers.entity;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "co_demand_supporter")
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class CoDemandSupporter {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "pool_id", nullable = false) private Long poolId;
    @Column(name = "user_id", nullable = false) private Long userId;
}
