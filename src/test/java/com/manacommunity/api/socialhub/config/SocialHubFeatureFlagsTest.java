package com.manacommunity.api.socialhub.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("Social Hub Feature Flags Test Suite")
class SocialHubFeatureFlagsTest {

    @Test
    @DisplayName("All switches default to disabled")
    void defaultsDisabled() {
        SocialHubFeatureFlags flags = new SocialHubFeatureFlags(false, "", false, false, "", "");

        assertFalse(flags.isEnabled());
        assertFalse(flags.isCommunityEnabled(1L));
        assertFalse(flags.isReadEnabled(1L));
        assertFalse(flags.isWriteEnabled(1L));
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> flags.assertWriteAllowed(1L));
        assertEquals(404, ex.getStatusCode().value());
    }

    @Test
    @DisplayName("Master switch alone does not enable canonical reads or writes")
    void masterSwitchAloneStillClosed() {
        SocialHubFeatureFlags flags = new SocialHubFeatureFlags(true, "", false, false, "", "");

        assertTrue(flags.isCommunityEnabled(1L));
        assertFalse(flags.isReadEnabled(1L));
        assertFalse(flags.isWriteEnabled(1L));
    }

    @Test
    @DisplayName("Community allowlist limits both reads and writes")
    void communityAllowlist() {
        SocialHubFeatureFlags flags = new SocialHubFeatureFlags(true, "10, 20", true, true, "", "");

        assertTrue(flags.isReadEnabled(10L));
        assertTrue(flags.isWriteEnabled(20L));
        assertFalse(flags.isReadEnabled(30L));
        assertFalse(flags.isWriteEnabled(30L));
        assertThrows(ResponseStatusException.class, () -> flags.assertReadAllowed(30L));
        assertThrows(ResponseStatusException.class, () -> flags.assertWriteAllowed(30L));
    }

    @Test
    @DisplayName("Capability allowlists gate read and write independently")
    void capabilityAllowlists() {
        SocialHubFeatureFlags flags = new SocialHubFeatureFlags(
                true, "", true, true, "ANALYTICS", "KITTY_LEDGER");

        assertTrue(flags.isCapabilityReadEnabled(1L, "analytics"));
        assertFalse(flags.isCapabilityReadEnabled(1L, "GAMES"));
        assertTrue(flags.isCapabilityWriteEnabled(1L, "kitty_ledger"));
        assertFalse(flags.isCapabilityWriteEnabled(1L, "ANALYTICS"));
        assertThrows(ResponseStatusException.class,
                () -> flags.assertCapabilityReadAllowed(1L, "GAMES"));
        assertThrows(ResponseStatusException.class,
                () -> flags.assertCapabilityWriteAllowed(1L, "ANALYTICS"));
    }

    @Test
    @DisplayName("Empty capability allowlists allow all capabilities when base switches are enabled")
    void emptyCapabilityAllowlistAllowsAll() {
        SocialHubFeatureFlags flags = new SocialHubFeatureFlags(true, "", true, true, "", "");

        assertTrue(flags.isCapabilityReadEnabled(1L, "CHAT"));
        assertTrue(flags.isCapabilityWriteEnabled(1L, "EXPENSES"));
    }
}
