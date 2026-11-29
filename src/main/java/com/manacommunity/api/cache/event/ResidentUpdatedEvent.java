package com.manacommunity.api.cache.event;

import lombok.Getter;
import org.springframework.context.ApplicationEvent;

@Getter
public class ResidentUpdatedEvent extends ApplicationEvent {

    private final Long communityId;
    private final Long userId;

    public ResidentUpdatedEvent(Object source, Long communityId, Long userId) {
        super(source);
        this.communityId = communityId;
        this.userId = userId;
    }
}
