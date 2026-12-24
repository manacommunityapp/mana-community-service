package com.manacommunity.api.sports.dto;

import java.time.LocalDateTime;

/** A broadcast that is on air now; {@code id} is the match or event id. */
public record LiveStreamSummary(Long id, String title, LocalDateTime startedAt) {
}
