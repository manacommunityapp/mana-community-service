package com.manacommunity.api.socialhub.config;

import com.manacommunity.api.constants.ModuleConstants;
import com.manacommunity.api.service.CommunityModuleService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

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

    @Test
    @DisplayName("Compatibility and dual-run switches default off")
    void compatAndDualRunDefaultOff() {
        SocialHubFeatureFlags flags = new SocialHubFeatureFlags(
                true, "", true, true, false, false, "", "");

        assertTrue(flags.isReadEnabled(1L));
        assertFalse(flags.isCompatReadEnabled(1L));
        assertFalse(flags.isDualRunEnabled(1L));
        assertFalse(flags.isCompatReadSwitchOn());
        assertFalse(flags.isDualRunSwitchOn());
    }

    @Test
    @DisplayName("Compatibility and dual-run require canonical reads and community allowlist")
    void compatAndDualRunRequireCanonicalReadsAndAllowlist() {
        SocialHubFeatureFlags flags = new SocialHubFeatureFlags(
                true, "10", true, false, true, true, "", "");

        assertTrue(flags.isCompatReadEnabled(10L));
        assertTrue(flags.isDualRunEnabled(10L));
        assertFalse(flags.isCompatReadEnabled(20L));
        assertFalse(flags.isDualRunEnabled(20L));

        SocialHubFeatureFlags masterOff = new SocialHubFeatureFlags(
                false, "10", true, false, true, true, "", "");
        assertFalse(masterOff.isCompatReadEnabled(10L));
        assertFalse(masterOff.isDualRunEnabled(10L));

        SocialHubFeatureFlags readOff = new SocialHubFeatureFlags(
                true, "10", false, false, true, true, "", "");
        assertFalse(readOff.isCompatReadEnabled(10L));
        assertFalse(readOff.isDualRunEnabled(10L));
    }

    @Test
    @DisplayName("Admin Hub module enablement controls Social Hub availability per community")
    void adminHubModuleEnablementDrivesSocialHub() {
        CommunityModuleService moduleService = mock(CommunityModuleService.class);
        when(moduleService.isModuleEnabled(10L, ModuleConstants.MODULE_SOCIAL_CIRCLES)).thenReturn(true);
        when(moduleService.isModuleEnabled(20L, ModuleConstants.MODULE_SOCIAL_CIRCLES)).thenReturn(false);

        SocialHubFeatureFlags flags = new SocialHubFeatureFlags(
                false, "", false, false, false, false, "", "", moduleService);

        assertTrue(flags.isCommunityEnabled(10L));
        assertTrue(flags.isReadEnabled(10L));
        assertTrue(flags.isWriteEnabled(10L));
        assertTrue(flags.isCapabilityReadEnabled(10L, "KITTY_LEDGER"));

        assertFalse(flags.isCommunityEnabled(20L));
        assertFalse(flags.isReadEnabled(20L));
        assertFalse(flags.isWriteEnabled(20L));
        assertThrows(ResponseStatusException.class, () -> flags.assertReadAllowed(20L));
        assertThrows(ResponseStatusException.class, () -> flags.assertWriteAllowed(20L));
    }
}
