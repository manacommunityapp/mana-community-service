package com.manacommunity.api.events.dto;

import com.manacommunity.api.events.entity.EventCommunity;

import java.time.LocalDate;
import java.time.LocalTime;

/**
 * Minimal scalar projection for active/upcoming events shown in the Feed ticker.
 */
public interface EventTickerView {
    Long getId();
    String getTitle();
    EventCommunity.EventType getType();
    String getCategory();
    EventCommunity.EventStatus getStatus();
    LocalDate getStartDate();
    LocalDate getEndDate();
    LocalTime getStartTime();
    LocalTime getEndTime();
    String getVenue();
    String getLocation();
    EventCommunity.PriceType getPriceType();
}
