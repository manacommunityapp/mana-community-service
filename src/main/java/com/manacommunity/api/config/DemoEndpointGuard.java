package com.manacommunity.api.config;

import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/** Keeps fixture-seeding endpoints unavailable unless an explicit non-production profile is active. */
@Component
public class DemoEndpointGuard {
    private final Environment environment;

    public DemoEndpointGuard(Environment environment) {
        this.environment = environment;
    }

    public void requireEnabled() {
        if (!isEnabled()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Demo data seeding is disabled.");
        }
    }

    public boolean isEnabled() {
        return environment.acceptsProfiles(Profiles.of("local", "dev", "test"));
    }
}
