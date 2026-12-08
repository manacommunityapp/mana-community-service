package com.manacommunity.api.unit.service;

import com.manacommunity.api.constants.ModuleConstants;
import com.manacommunity.api.constants.permissions.GuardPermissions;
import com.manacommunity.api.constants.permissions.HomeServicePermissions;
import com.manacommunity.api.constants.permissions.ParkingPermissions;
import com.manacommunity.api.controller.CommunityModuleController;
import com.manacommunity.api.dto.ModuleCatalogResponse;
import com.manacommunity.api.service.CommunityModuleService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@DisplayName("Canonical v2 Module Catalog")
class ModuleCatalogTest {

    @Test
    @DisplayName("Catalog keys, labels, categories, sortOrders, and aliases are consistent and conflict-free")
    void catalogIntegrity() {
        Set<String> keys = new HashSet<>();
        Set<Integer> sortOrders = new HashSet<>();

        for (ModuleConstants.ModuleCatalogDef def : ModuleConstants.MODULE_CATALOG) {
            assertThat(def.key()).isNotBlank();
            assertThat(def.label()).isNotBlank();
            assertThat(def.category()).isNotBlank();
            assertThat(keys.add(def.key()))
                    .as("Duplicate canonical module key: %s", def.key())
                    .isTrue();
            assertThat(sortOrders.add(def.sortOrder()))
                    .as("Duplicate sortOrder %s on %s", def.sortOrder(), def.key())
                    .isTrue();
            if (def.parentModuleKey() != null) {
                assertThat(ModuleConstants.CATALOG_BY_KEY)
                        .as("Unknown parentModuleKey %s on %s", def.parentModuleKey(), def.key())
                        .containsKey(def.parentModuleKey());
            }
            for (String parent : def.inheritEnabledFrom()) {
                assertThat(ModuleConstants.CATALOG_BY_KEY)
                        .as("Unknown inheritEnabledFrom %s on %s", parent, def.key())
                        .containsKey(parent);
            }
        }

        assertThat(ModuleConstants.ALL_MODULES).hasSize(ModuleConstants.MODULE_CATALOG.size());

        ModuleConstants.MODULE_ALIASES.forEach((alias, target) -> {
            assertThat(keys)
                    .as("Alias %s must not shadow a canonical module key", alias)
                    .doesNotContain(alias);
            assertThat(keys)
                    .as("Alias %s points to unknown canonical key %s", alias, target)
                    .contains(target);
        });
    }

    @Test
    @DisplayName("All Web routes.tsx keys and Mobile module keys resolve to canonical catalog entries")
    void webAndMobileKeysResolveToCatalog() {
        List<String> clientKeys = List.of(
                "ACADEMY", "ADMIN", "ADMIN_HUB", "AMENITY_MGMT", "BOOKINGS", "COMMERCE",
                "COMMUNITY_FEED", "COMMUNITY_GRAPH", "COMMUNITY_HIGHLIGHT", "COMMUNITY_MGMT",
                "COMMUNITY_OFFERS", "COMMUNITY_PINS", "CPOS", "EMERGENCY", "ENTERTAINMENT",
                "EVENTS", "FACILITIES", "FINANCE_MGMT", "FOOD_OS", "GOVERNANCE", "GROUP_BUYING",
                "GUARDS", "HEALTH", "HELPDESK", "HELPDESK_MGMT", "HOME_SERVICES", "HRM",
                "INSURANCE", "IOT_MGMT", "JEWELLERY", "JOBS", "MAINTENANCE", "MANA_PAY",
                "MANAKIT_TOOLS", "MARKETPLACE", "MOVIES", "NOTICES", "PARKING", "PARKING_MGMT",
                "PAYMENTS", "POLLS", "SAFETY", "SERVICE_PLATFORM", "SPORTS", "TRIPS",
                "VENDOR_MANAGEMENT", "VISITORS"
        );

        Set<String> canonicalKeys = ModuleConstants.ALL_MODULES.stream()
                .map(ModuleConstants.ModuleDef::key)
                .collect(Collectors.toSet());

        for (String clientKey : clientKeys) {
            String resolved = ModuleConstants.resolveCanonicalKey(clientKey);
            assertThat(canonicalKeys)
                    .as("Client key %s resolved to %s which is missing from canonical ALL_MODULES", clientKey, resolved)
                    .contains(resolved);
        }
    }

    @Test
    @DisplayName("Separated domain permissions bind to their standalone canonical modules")
    void separatedPermissionBindings() {
        assertThat(ModuleConstants.getModuleForPermission(GuardPermissions.VIEW_GUARDS))
                .isEqualTo(ModuleConstants.MODULE_GUARDS);
        assertThat(ModuleConstants.getModuleForPermission(ParkingPermissions.VIEW_PARKING))
                .isEqualTo(ModuleConstants.MODULE_PARKING);
        assertThat(ModuleConstants.getModuleForPermission(HomeServicePermissions.VIEW_HOME_SERVICE))
                .isEqualTo(ModuleConstants.MODULE_HOME_SERVICES);
    }

    @Test
    @DisplayName("GET /api/community-modules/catalog returns canonical v2 catalog and aliases")
    void catalogEndpointReturnsCatalog() throws Exception {
        CommunityModuleService mockService = mock(CommunityModuleService.class);
        when(mockService.getCatalog()).thenReturn(new ModuleCatalogResponse(
                ModuleConstants.CATALOG_VERSION,
                ModuleConstants.MODULE_CATALOG,
                ModuleConstants.MODULE_ALIASES
        ));

        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new CommunityModuleController(mockService))
                .setMessageConverters(new MappingJackson2HttpMessageConverter())
                .build();

        mockMvc.perform(get("/api/community-modules/catalog").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value("v2"))
                .andExpect(jsonPath("$.modules").isArray())
                .andExpect(jsonPath("$.aliases.MOVIES").value("ENTERTAINMENT"))
                .andExpect(jsonPath("$.aliases.PARKING_MGMT").value("PARKING"));
    }

    @Test
    @DisplayName("isMenuEnabledForModules blocks disabled module menus and allows enabled/unmapped ones")
    void menuEnabledForModulesFiltering() {
        List<String> enabled = List.of("COMMUNITY_FEED", "SPORTS", "JEWELLERY");

        assertThat(ModuleConstants.isMenuEnabledForModules("sports", enabled)).isTrue();
        assertThat(ModuleConstants.isMenuEnabledForModules("jewellery", enabled)).isTrue();
        assertThat(ModuleConstants.isMenuEnabledForModules("education", enabled)).isFalse();
        assertThat(ModuleConstants.isMenuEnabledForModules("surveys", enabled)).isFalse();
        assertThat(ModuleConstants.isMenuEnabledForModules("academy", enabled)).isFalse();
        assertThat(ModuleConstants.isMenuEnabledForModules("maintenance", enabled)).isFalse();
        assertThat(ModuleConstants.isMenuEnabledForModules("sports", List.of())).isFalse();
        assertThat(ModuleConstants.isMenuEnabledForModules("privacy", List.of())).isTrue();
    }

    @Test
    @DisplayName("Optional standalone modules must not auto-inherit enabled state from parent modules")
    void optionalModulesDoNotAutoInherit() {
        List<String> nonInheriting = List.of(
                ModuleConstants.MODULE_COMMUNITY_PINS,
                ModuleConstants.MODULE_SOCIAL_CIRCLES,
                ModuleConstants.MODULE_MANAKIT_TOOLS,
                ModuleConstants.MODULE_COMMUNITY_OFFERS,
                ModuleConstants.MODULE_HRM,
                ModuleConstants.MODULE_GOVERNANCE,
                ModuleConstants.MODULE_CLUBHOUSE_POS,
                ModuleConstants.MODULE_IOT_MGMT,
                ModuleConstants.MODULE_BUILDER_HANDOVER
        );

        for (String key : nonInheriting) {
            ModuleConstants.ModuleCatalogDef def = ModuleConstants.CATALOG_BY_KEY.get(key);
            assertThat(def).as("Catalog definition for %s", key).isNotNull();
            assertThat(def.inheritEnabledFrom())
                    .as("Optional module %s should not auto-inherit on community backfill", key)
                    .isEmpty();
        }
    }

    @Test
    @DisplayName("CommunityPinController and KittyParty controllers enforce @ModuleRequired on endpoints")
    void pinsAndSocialCircleEndpointsHaveModuleRequired() {
        List<Class<?>> pinControllers = List.of(
                com.manacommunity.api.pins.controller.CommunityPinController.class
        );
        for (Class<?> controller : pinControllers) {
            long guarded = java.util.Arrays.stream(controller.getDeclaredMethods())
                    .filter(m -> java.lang.reflect.Modifier.isPublic(m.getModifiers())
                            && !m.getName().contains("$"))
                    .filter(m -> {
                        var ann = m.getAnnotation(com.manacommunity.api.module.ModuleRequired.class);
                        return ann != null && java.util.Arrays.asList(ann.value()).contains(ModuleConstants.MODULE_COMMUNITY_PINS);
                    })
                    .count();
            assertThat(guarded).as("Guarded methods on %s", controller.getSimpleName()).isGreaterThanOrEqualTo(4);
        }

        List<Class<?>> socialCircleControllers = List.of(
                com.manacommunity.api.socialcircle.controller.KittyPartyCircleController.class,
                com.manacommunity.api.socialcircle.controller.KittyPartyEventController.class,
                com.manacommunity.api.socialcircle.controller.KittyPartyExpenseController.class,
                com.manacommunity.api.socialcircle.controller.KittyPartyHousieController.class,
                com.manacommunity.api.socialcircle.controller.KittyPartyLedgerController.class,
                com.manacommunity.api.socialcircle.controller.KittyPartyPostController.class,
                com.manacommunity.api.socialcircle.controller.KittyPartyVendorPackageController.class
        );
        for (Class<?> controller : socialCircleControllers) {
            long publicEndpoints = java.util.Arrays.stream(controller.getDeclaredMethods())
                    .filter(m -> java.lang.reflect.Modifier.isPublic(m.getModifiers())
                            && !m.getName().contains("$"))
                    .count();
            long guarded = java.util.Arrays.stream(controller.getDeclaredMethods())
                    .filter(m -> java.lang.reflect.Modifier.isPublic(m.getModifiers())
                            && !m.getName().contains("$"))
                    .filter(m -> {
                        var ann = m.getAnnotation(com.manacommunity.api.module.ModuleRequired.class);
                        return ann != null && java.util.Arrays.asList(ann.value()).contains(ModuleConstants.MODULE_SOCIAL_CIRCLES);
                    })
                    .count();
            assertThat(guarded)
                    .as("All public endpoints on %s must require SOCIAL_CIRCLES", controller.getSimpleName())
                    .isEqualTo(publicEndpoints)
                    .isGreaterThan(0);
        }
    }
}
