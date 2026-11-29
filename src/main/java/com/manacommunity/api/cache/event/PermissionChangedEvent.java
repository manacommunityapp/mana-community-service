package com.manacommunity.api.cache.event;

import lombok.Getter;
import org.springframework.context.ApplicationEvent;

@Getter
public class PermissionChangedEvent extends ApplicationEvent {

    private final Long userId;
    private final Long roleId;

    public PermissionChangedEvent(Object source, Long userId, Long roleId) {
        super(source);
        this.userId = userId;
        this.roleId = roleId;
    }
}
