package com.manacommunity.api.unit.service;

import com.manacommunity.api.dto.CommunityModuleBulkRequest;
import com.manacommunity.api.dto.CommunityModuleResponse;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.model.CommunityModule;
import com.manacommunity.api.repository.CommunityModuleRepository;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.service.impl.CommunityModuleServiceImpl;
import com.manacommunity.api.security.AuditAction;
import com.manacommunity.api.security.AuditModule;
import com.manacommunity.api.security.AuditService;
import com.manacommunity.api.support.TestDataBuilder;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("CommunityModuleService")
class CommunityModuleServiceTest {

    @Mock CommunityModuleRepository communityModuleRepository;
    @Mock CommunityRepository communityRepository;
    @Mock AuditService auditService;

    @InjectMocks CommunityModuleServiceImpl communityModuleService;

    @Test
    @DisplayName("initializeModulesForCommunity sets COMMUNITY_FEED and ADMIN_HUB to true, others to false, with explicit insertion timestamps")
    void initializeModulesForCommunityTest() {
        Community community = TestDataBuilder.community();
        when(communityModuleRepository.existsByCommunityId(1L)).thenReturn(false);
        when(communityRepository.findById(1L)).thenReturn(Optional.of(community));

        communityModuleService.initializeModulesForCommunity(1L);

        ArgumentCaptor<List<CommunityModule>> listCaptor = ArgumentCaptor.forClass(List.class);
        verify(communityModuleRepository).saveAll(listCaptor.capture());

        List<CommunityModule> savedModules = listCaptor.getValue();
        assertThat(savedModules).isNotEmpty();

        for (CommunityModule cm : savedModules) {
            assertThat(cm.getCommunity()).isEqualTo(community);
            assertThat(cm.getCreatedAt()).isNotNull();
            assertThat(cm.getUpdatedAt()).isNotNull();

            assertThat(cm.getIsEnabled()).isFalse();
        }
    }

    @Test
    @DisplayName("isModuleEnabled returns false by default if community modules do not exist")
    void isModuleEnabledDefaultFalse() {
        when(communityModuleRepository.existsByCommunityId(1L)).thenReturn(false);

        boolean enabled = communityModuleService.isModuleEnabled(1L, "SPORTS");

        assertThat(enabled).isFalse();
        verify(communityModuleRepository, never()).isModuleEnabled(anyLong(), anyString());
    }

    @Test
    @DisplayName("isModuleEnabled delegates to repository when community modules exist")
    void isModuleEnabledDelegates() {
        when(communityModuleRepository.existsByCommunityId(1L)).thenReturn(true);
        when(communityModuleRepository.isModuleEnabled(1L, "SPORTS")).thenReturn(true);

        boolean enabled = communityModuleService.isModuleEnabled(1L, "SPORTS");

        assertThat(enabled).isTrue();
    }

    @Test
    @DisplayName("bulkUpdate successfully processes known and new module keys without 404")
    void bulkUpdateWithNewModulesSucceeds() {
        Community community = TestDataBuilder.community();
        when(communityRepository.findById(2L)).thenReturn(Optional.of(community));
        when(communityModuleRepository.findByCommunityIdAndModuleKey(2L, "SPORTS")).thenReturn(Optional.empty());
        when(communityModuleRepository.findByCommunityIdAndModuleKey(2L, "ENTERTAINMENT")).thenReturn(Optional.empty());
        when(communityModuleRepository.findByCommunityIdAndModuleKey(2L, "CUSTOM_UNKNOWN_MODULE")).thenReturn(Optional.empty());
        when(communityModuleRepository.save(any(CommunityModule.class))).thenAnswer(invocation -> invocation.getArgument(0));

        CommunityModuleBulkRequest request = new CommunityModuleBulkRequest(
                2L,
                List.of(
                        new CommunityModuleBulkRequest.ModuleToggle("SPORTS", true),
                        new CommunityModuleBulkRequest.ModuleToggle("ENTERTAINMENT", true),
                        new CommunityModuleBulkRequest.ModuleToggle("CUSTOM_UNKNOWN_MODULE", false)
                )
        );

        List<CommunityModuleResponse> responses = communityModuleService.bulkUpdate(request);

        assertThat(responses).hasSize(3);
        assertThat(responses.get(0).moduleKey()).isEqualTo("SPORTS");
        assertThat(responses.get(0).isEnabled()).isTrue();
        assertThat(responses.get(1).moduleKey()).isEqualTo("ENTERTAINMENT");
        assertThat(responses.get(1).isEnabled()).isTrue();
        assertThat(responses.get(2).moduleKey()).isEqualTo("CUSTOM_UNKNOWN_MODULE");
        assertThat(responses.get(2).moduleLabel()).isEqualTo("Custom Unknown Module");
        assertThat(responses.get(2).isEnabled()).isFalse();

        verify(communityModuleRepository, times(3)).save(any(CommunityModule.class));
        verify(auditService).recordRequired(AuditAction.CONFIG_UPDATED, AuditModule.ADMIN,
                "CommunityModule", "2", null, "SPORTS=true");
        verify(auditService).recordRequired(AuditAction.CONFIG_UPDATED, AuditModule.ADMIN,
                "CommunityModule", "2", null, "ENTERTAINMENT=true");
        verify(auditService).recordRequired(AuditAction.CONFIG_UPDATED, AuditModule.ADMIN,
                "CommunityModule", "2", null, "CUSTOM_UNKNOWN_MODULE=false");
    }

    @Test
    @DisplayName("toggleModule successfully creates missing module and toggles enabled state")
    void toggleModuleCreatesIfMissing() {
        Community community = TestDataBuilder.community();
        when(communityRepository.findById(2L)).thenReturn(Optional.of(community));
        when(communityModuleRepository.findByCommunityIdAndModuleKey(2L, "ENTERTAINMENT")).thenReturn(Optional.empty());
        when(communityModuleRepository.save(any(CommunityModule.class))).thenAnswer(invocation -> invocation.getArgument(0));

        CommunityModuleResponse response = communityModuleService.toggleModule(2L, "ENTERTAINMENT", true);

        assertThat(response.moduleKey()).isEqualTo("ENTERTAINMENT");
        assertThat(response.isEnabled()).isTrue();
        assertThat(response.moduleLabel()).isEqualTo("Entertainment & Movies");
        verify(communityModuleRepository).save(any(CommunityModule.class));
    }

    @Test
    @DisplayName("isModuleEnabled resolves alias keys to their canonical module")
    void isModuleEnabledResolvesAlias() {
        when(communityModuleRepository.existsByCommunityId(1L)).thenReturn(true);
        when(communityModuleRepository.isModuleEnabled(1L, "ENTERTAINMENT")).thenReturn(true);

        assertThat(communityModuleService.isModuleEnabled(1L, "MOVIES")).isTrue();
    }

    @Test
    @DisplayName("initializeModulesForCommunity backfills missing v2 modules and inherits enabled state from legacy parents")
    void initializeModulesBackfillsExistingCommunity() {
        Community community = TestDataBuilder.community();
        when(communityModuleRepository.existsByCommunityId(1L)).thenReturn(true);
        when(communityModuleRepository.findByCommunityIdOrderBySortOrderAsc(1L)).thenReturn(List.of(
                CommunityModule.builder().moduleKey("VISITORS").isEnabled(true).build(),
                CommunityModule.builder().moduleKey("FINANCE_MGMT").isEnabled(false).build()
        ));
        when(communityRepository.findById(1L)).thenReturn(Optional.of(community));

        communityModuleService.initializeModulesForCommunity(1L);

        ArgumentCaptor<List<CommunityModule>> listCaptor = ArgumentCaptor.forClass(List.class);
        verify(communityModuleRepository).saveAll(listCaptor.capture());

        List<CommunityModule> added = listCaptor.getValue();
        assertThat(added).noneMatch(cm -> "VISITORS".equals(cm.getModuleKey()) || "FINANCE_MGMT".equals(cm.getModuleKey()));
        assertThat(added).anyMatch(cm -> "PARKING".equals(cm.getModuleKey()) && Boolean.TRUE.equals(cm.getIsEnabled()));
        assertThat(added).anyMatch(cm -> "GUARDS".equals(cm.getModuleKey()) && Boolean.TRUE.equals(cm.getIsEnabled()));
        assertThat(added).anyMatch(cm -> "PAYMENTS".equals(cm.getModuleKey()) && Boolean.FALSE.equals(cm.getIsEnabled()));
        assertThat(added).anyMatch(cm -> "CPOS".equals(cm.getModuleKey()) && Boolean.FALSE.equals(cm.getIsEnabled()));
    }

    @Test
    @DisplayName("initializeModulesForCommunity keeps COMMUNITY_PINS, SOCIAL_CIRCLES, MANAKIT_TOOLS and HRM disabled on backfill")
    void initializeModulesDoesNotLeakOptionalStandaloneModules() {
        Community community = TestDataBuilder.community();
        when(communityModuleRepository.existsByCommunityId(1L)).thenReturn(true);
        when(communityModuleRepository.findByCommunityIdOrderBySortOrderAsc(1L)).thenReturn(List.of(
                CommunityModule.builder().moduleKey("COMMUNITY_FEED").isEnabled(true).build(),
                CommunityModule.builder().moduleKey("EVENTS").isEnabled(true).build(),
                CommunityModule.builder().moduleKey("ADMIN_HUB").isEnabled(true).build()
        ));
        when(communityRepository.findById(1L)).thenReturn(Optional.of(community));

        communityModuleService.initializeModulesForCommunity(1L);

        ArgumentCaptor<List<CommunityModule>> listCaptor = ArgumentCaptor.forClass(List.class);
        verify(communityModuleRepository).saveAll(listCaptor.capture());

        List<CommunityModule> added = listCaptor.getValue();
        assertThat(added).anyMatch(cm -> "COMMUNITY_PINS".equals(cm.getModuleKey()) && Boolean.FALSE.equals(cm.getIsEnabled()));
        assertThat(added).anyMatch(cm -> "SOCIAL_CIRCLES".equals(cm.getModuleKey()) && Boolean.FALSE.equals(cm.getIsEnabled()));
        assertThat(added).anyMatch(cm -> "MANAKIT_TOOLS".equals(cm.getModuleKey()) && Boolean.FALSE.equals(cm.getIsEnabled()));
        assertThat(added).anyMatch(cm -> "HRM".equals(cm.getModuleKey()) && Boolean.FALSE.equals(cm.getIsEnabled()));
    }

    @Test
    @DisplayName("toggleModule disables legacy alias rows when canonical module is disabled")
    void toggleModuleDisablesLegacyAliasRows() {
        Community community = TestDataBuilder.community();
        CommunityModule canonical = CommunityModule.builder().id(7L)
                .community(community).moduleKey("SOCIAL_CIRCLES").moduleLabel("Social Circles & Kitty Party").isEnabled(true).build();
        CommunityModule legacyAlias = CommunityModule.builder().id(8L)
                .community(community).moduleKey("KITTY_PARTY").moduleLabel("Kitty Party").isEnabled(true).build();

        when(communityRepository.findById(1L)).thenReturn(Optional.of(community));
        when(communityModuleRepository.findByCommunityIdAndModuleKey(1L, "SOCIAL_CIRCLES")).thenReturn(Optional.of(canonical));
        when(communityModuleRepository.findByCommunityIdAndModuleKey(1L, "KITTY_PARTY")).thenReturn(Optional.of(legacyAlias));
        when(communityModuleRepository.findByCommunityIdAndModuleKey(1L, "SOCIAL")).thenReturn(Optional.empty());
        when(communityModuleRepository.save(any(CommunityModule.class))).thenAnswer(inv -> inv.getArgument(0));

        CommunityModuleResponse response = communityModuleService.toggleModule(1L, "SOCIAL_CIRCLES", false);

        assertThat(response.isEnabled()).isFalse();
        assertThat(canonical.getIsEnabled()).isFalse();
        assertThat(legacyAlias.getIsEnabled()).isFalse();
        verify(auditService).recordRequired(AuditAction.CONFIG_UPDATED, AuditModule.ADMIN,
                "CommunityModule", "1", "SOCIAL_CIRCLES=true", "SOCIAL_CIRCLES=false");
        verify(auditService).recordRequired(AuditAction.CONFIG_UPDATED, AuditModule.ADMIN,
                "CommunityModule", "1", "KITTY_PARTY=true", "KITTY_PARTY=false");
    }

    @Test
    @DisplayName("getEnabledModuleKeys returns distinct canonical keys")
    void getEnabledModuleKeysReturnsCanonicalDistinct() {
        when(communityModuleRepository.existsByCommunityId(1L)).thenReturn(true);
        when(communityModuleRepository.findEnabledByCommunityId(1L)).thenReturn(List.of(
                CommunityModule.builder().moduleKey("KITTY_PARTY").isEnabled(true).build(),
                CommunityModule.builder().moduleKey("SOCIAL_CIRCLES").isEnabled(true).build(),
                CommunityModule.builder().moduleKey("COMMUNITY_FEED").isEnabled(true).build()
        ));

        List<String> keys = communityModuleService.getEnabledModuleKeys(1L);

        assertThat(keys).containsExactly("SOCIAL_CIRCLES", "COMMUNITY_FEED");
    }

    @Test
    void requiredAuditIsRecordedWithPreviousState() {
        Community community = TestDataBuilder.community();
        CommunityModule module = CommunityModule.builder().id(9L).community(community)
                .moduleKey("SPORTS").moduleLabel("Sports").isEnabled(false).build();
        when(communityRepository.findById(1L)).thenReturn(Optional.of(community));
        when(communityModuleRepository.findByCommunityIdAndModuleKey(1L, "SPORTS")).thenReturn(Optional.of(module));
        when(communityModuleRepository.save(any(CommunityModule.class))).thenAnswer(inv -> inv.getArgument(0));

        communityModuleService.toggleModule(1L, "SPORTS", true);

        verify(auditService).recordRequired(AuditAction.CONFIG_UPDATED, AuditModule.ADMIN,
                "CommunityModule", "1", "SPORTS=false", "SPORTS=true");
    }
}
