package com.manacommunity.api.cache.event;

import lombok.Getter;
import org.springframework.context.ApplicationEvent;

@Getter
public class ShiftChangedEvent extends ApplicationEvent {

    private final Long communityId;

    public ShiftChangedEvent(Object source, Long communityId) {
        super(source);
        this.communityId = communityId;
    }
}
