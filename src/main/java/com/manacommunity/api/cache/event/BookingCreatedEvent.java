package com.manacommunity.api.cache.event;

import lombok.Getter;
import org.springframework.context.ApplicationEvent;

@Getter
public class BookingCreatedEvent extends ApplicationEvent {

    private final Long amenityId;
    private final String date;

    public BookingCreatedEvent(Object source, Long amenityId, String date) {
        super(source);
        this.amenityId = amenityId;
        this.date = date;
    }
}
