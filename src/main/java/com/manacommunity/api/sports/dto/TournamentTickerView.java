package com.manacommunity.api.sports.dto;

import com.manacommunity.api.sports.model.SportsEventStatus;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Minimal scalar projection for active/upcoming tournaments shown in the Feed ticker.
 */
public interface TournamentTickerView {
    Long getId();
    String getName();
    SportsEventStatus getRegistrationStatus();
    LocalDate getEventDateStart();
    LocalDate getEventDateEnd();
    LocalDate getRegistrationDateStart();
    LocalDate getRegistrationDateEnd();
    String getStartTime();
    String getDueTime();
    LocalDateTime getUpdatedAt();
}
