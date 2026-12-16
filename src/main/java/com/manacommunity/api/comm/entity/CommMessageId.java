package com.manacommunity.api.comm.entity;

import lombok.*;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.UUID;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class CommMessageId implements Serializable {
    private UUID id;
    private LocalDateTime createdAt;
}
