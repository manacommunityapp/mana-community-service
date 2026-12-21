package com.manacommunity.api.service.impl;

import com.manacommunity.api.constants.ModuleConstants;
import com.manacommunity.api.dto.CommunityModuleBulkRequest;
import com.manacommunity.api.dto.CommunityModuleResponse;
import com.manacommunity.api.dto.ModuleCatalogResponse;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.model.CommunityModule;
import com.manacommunity.api.repository.CommunityModuleRepository;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.service.CommunityModuleService;
import com.manacommunity.api.security.AuditAction;
import com.manacommunity.api.security.AuditModule;
import com.manacommunity.api.security.AuditService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class CommunityModuleServiceImpl implements CommunityModuleService {

    private final CommunityModuleRepository communityModuleRepo;
    private final CommunityRepository communityRepo;
    private final AuditService auditService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private org.springframework.data.redis.core.StringRedisTemplate redisTemplate;

    @Override
    public ModuleCatalogResponse getCatalog() {
        return new ModuleCatalogResponse(
                ModuleConstants.CATALOG_VERSION,
                ModuleConstants.MODULE_CATALOG,
                ModuleConstants.MODULE_ALIASES
        );
    }

    @Override
    @Transactional(readOnly = true)
    public List<CommunityModuleResponse> getModulesForCommunity(Long communityId) {
        return communityModuleRepo.findByCommunityIdOrderBySortOrderAsc(communityId).stream()
                .map(this::toResponse)
                .toList();
    }

    @Override
    @Transactional
    public List<String> getEnabledModuleKeys(Long communityId) {
        if (communityId == null) {
            return java.util.Collections.emptyList();
        }
        if (!communityModuleRepo.existsByCommunityId(communityId)) {
            initializeModulesForCommunity(communityId);
        }
        return communityModuleRepo.findEnabledByCommunityId(communityId).stream()
                .map(cm -> ModuleConstants.resolveCanonicalKey(cm.getModuleKey()))
                .distinct()
                .toList();
    }

    @Override
    @Transactional
    public CommunityModuleResponse toggleModule(Long communityId, String moduleKey, boolean enabled) {
        Community community = communityRepo.findById(communityId)
                .orElseThrow(() -> new ResourceNotFoundException("Community", communityId));

        CommunityModule cm = findOrCreateModuleRow(community, communityId, moduleKey);
        CommunityModuleResponse response = saveModuleState(communityId, cm, enabled);
        syncAliasRows(communityId, moduleKey, enabled);
        evictRedisCacheAfterCommit(communityId);
        return response;
    }

    @Override
    @Transactional
    public List<CommunityModuleResponse> bulkUpdate(CommunityModuleBulkRequest request) {
        Community community = communityRepo.findById(request.communityId())
                .orElseThrow(() -> new ResourceNotFoundException("Community", request.communityId()));

        List<CommunityModuleResponse> results = request.modules().stream().map(toggle -> {
            CommunityModule cm = findOrCreateModuleRow(community, request.communityId(), toggle.moduleKey());
            CommunityModuleResponse saved = saveModuleState(request.communityId(), cm, toggle.isEnabled());
            syncAliasRows(request.communityId(), toggle.moduleKey(), toggle.isEnabled());
            return saved;
        }).toList();

        log.info("Bulk-updated {} modules for community {}", results.size(), request.communityId());
        evictRedisCacheAfterCommit(request.communityId());
        return results;
    }

    @Override
    @Transactional
    public void initializeModulesForCommunity(Long communityId) {
        if (!communityModuleRepo.existsByCommunityId(communityId)) {
            Community community = communityRepo.findById(communityId)
                    .orElseThrow(() -> new ResourceNotFoundException("Community", communityId));

            LocalDateTime now = LocalDateTime.now();
            List<CommunityModule> modules = ModuleConstants.ALL_MODULES.stream()
                    .map(def -> CommunityModule.builder()
                            .community(community)
                            .moduleKey(def.key())
                            .moduleLabel(def.label())
                            .isEnabled(false)
                            .sortOrder(def.sortOrder())
                            .createdAt(now)
                            .updatedAt(now)
                            .build())
                    .toList();

            communityModuleRepo.saveAll(modules);
            recordInitializedModules(communityId, modules);
            log.info("Initialized {} modules for community '{}'", modules.size(), community.getName());
            return;
        }

        List<CommunityModule> existing = communityModuleRepo.findByCommunityIdOrderBySortOrderAsc(communityId);
        Set<String> existingKeys = new HashSet<>();
        Set<String> enabledCanonicalKeys = new HashSet<>();
        for (CommunityModule cm : existing) {
            existingKeys.add(cm.getModuleKey());
            if (Boolean.TRUE.equals(cm.getIsEnabled())) {
                enabledCanonicalKeys.add(ModuleConstants.resolveCanonicalKey(cm.getModuleKey()));
            }
        }

        List<ModuleConstants.ModuleCatalogDef> toCreate = ModuleConstants.MODULE_CATALOG.stream()
                .filter(def -> !existingKeys.contains(def.key()))
                .toList();
        if (toCreate.isEmpty()) {
            return;
        }

        Community community = communityRepo.findById(communityId)
                .orElseThrow(() -> new ResourceNotFoundException("Community", communityId));

        LocalDateTime now = LocalDateTime.now();
        List<CommunityModule> missing = new ArrayList<>();
        for (ModuleConstants.ModuleCatalogDef def : toCreate) {
            boolean inheritEnabled = def.inheritEnabledFrom().stream()
                    .anyMatch(enabledCanonicalKeys::contains);
            missing.add(CommunityModule.builder()
                    .community(community)
                    .moduleKey(def.key())
                    .moduleLabel(def.label())
                    .isEnabled(inheritEnabled)
                    .sortOrder(def.sortOrder())
                    .createdAt(now)
                    .updatedAt(now)
                    .build());
        }

        communityModuleRepo.saveAll(missing);
        recordInitializedModules(communityId, missing);
        evictRedisCacheAfterCommit(communityId);
        log.info("Backfilled {} missing canonical modules for community '{}'", missing.size(), community.getName());
    }

    @Override
    @Transactional(readOnly = true)
    public boolean isModuleEnabled(Long communityId, String moduleKey) {
        if (!communityModuleRepo.existsByCommunityId(communityId)) {
            return false;
        }
        String canonicalKey = ModuleConstants.resolveCanonicalKey(moduleKey);
        if (communityModuleRepo.isModuleEnabled(communityId, canonicalKey)) {
            return true;
        }
        if (canonicalKey != null && !canonicalKey.equals(moduleKey)
                && communityModuleRepo.isModuleEnabled(communityId, moduleKey)) {
            return true;
        }
        ModuleConstants.ModuleCatalogDef def = ModuleConstants.CATALOG_BY_KEY.get(canonicalKey);
        if (def != null) {
            for (String alias : def.aliases()) {
                if (communityModuleRepo.isModuleEnabled(communityId, alias)) {
                    return true;
                }
            }
        }
        return false;
    }

    private CommunityModule findOrCreateModuleRow(Community community, Long communityId, String rawModuleKey) {
        String canonicalKey = ModuleConstants.resolveCanonicalKey(rawModuleKey);
        return communityModuleRepo.findByCommunityIdAndModuleKey(communityId, canonicalKey)
                .or(() -> canonicalKey != null && !canonicalKey.equals(rawModuleKey)
                        ? communityModuleRepo.findByCommunityIdAndModuleKey(communityId, rawModuleKey)
                        : Optional.empty())
                .orElseGet(() -> {
                    ModuleConstants.ModuleDef def = resolveModuleDef(canonicalKey);
                    LocalDateTime now = LocalDateTime.now();
                    return CommunityModule.builder()
                            .community(community)
                            .moduleKey(def.key())
                            .moduleLabel(def.label())
                            .isEnabled(false)
                            .sortOrder(def.sortOrder())
                            .createdAt(now)
                            .updatedAt(now)
                            .build();
                });
    }

    private void syncAliasRows(Long communityId, String rawModuleKey, boolean enabled) {
        if (enabled) {
            return;
        }
        String canonicalKey = ModuleConstants.resolveCanonicalKey(rawModuleKey);
        if (canonicalKey == null) {
            return;
        }
        if (!canonicalKey.equals(rawModuleKey)) {
            communityModuleRepo.findByCommunityIdAndModuleKey(communityId, canonicalKey)
                    .filter(row -> Boolean.TRUE.equals(row.getIsEnabled()))
                    .ifPresent(row -> {
                        saveModuleState(communityId, row, false);
                    });
        }
        ModuleConstants.ModuleCatalogDef def = ModuleConstants.CATALOG_BY_KEY.get(canonicalKey);
        if (def != null) {
            for (String alias : def.aliases()) {
                if (!alias.equals(rawModuleKey)) {
                    communityModuleRepo.findByCommunityIdAndModuleKey(communityId, alias)
                            .filter(row -> Boolean.TRUE.equals(row.getIsEnabled()))
                            .ifPresent(row -> {
                                saveModuleState(communityId, row, false);
                            });
                }
            }
        }
    }

    private CommunityModuleResponse saveModuleState(Long communityId, CommunityModule module, boolean enabled) {
        String before = module.getId() == null ? null : module.getModuleKey() + "=" + module.getIsEnabled();
        module.setIsEnabled(enabled);
        CommunityModule saved = communityModuleRepo.save(module);
        auditService.recordRequired(AuditAction.CONFIG_UPDATED, AuditModule.ADMIN,
                "CommunityModule", String.valueOf(communityId), before, saved.getModuleKey() + "=" + enabled);
        return toResponse(saved);
    }

    private void recordInitializedModules(Long communityId, List<CommunityModule> modules) {
        String added = modules.stream()
                .map(module -> module.getModuleKey() + "=" + module.getIsEnabled())
                .collect(java.util.stream.Collectors.joining(","));
        auditService.recordRequired(AuditAction.CONFIG_UPDATED, AuditModule.ADMIN,
                "CommunityModuleInitialization", String.valueOf(communityId), null, added);
    }

    private ModuleConstants.ModuleDef resolveModuleDef(String moduleKey) {
        String canonicalKey = ModuleConstants.resolveCanonicalKey(moduleKey);
        return ModuleConstants.ALL_MODULES.stream()
                .filter(m -> m.key().equals(canonicalKey))
                .findFirst()
                .orElseGet(() -> new ModuleConstants.ModuleDef(canonicalKey, formatLabel(canonicalKey), 99));
    }

    private String formatLabel(String moduleKey) {
        if (moduleKey == null || moduleKey.isBlank()) {
            return "Unknown Module";
        }
        String[] words = moduleKey.split("_");
        StringBuilder sb = new StringBuilder();
        for (String w : words) {
            if (!w.isEmpty()) {
                if (!sb.isEmpty()) sb.append(" ");
                sb.append(Character.toUpperCase(w.charAt(0)))
                  .append(w.substring(1).toLowerCase());
            }
        }
        return sb.toString();
    }

    private void evictRedisCacheAfterCommit(Long communityId) {
        Runnable eviction = () -> evictRedisCache(communityId);
        if (!org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) {
            eviction.run();
            return;
        }
        org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                new org.springframework.transaction.support.TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        eviction.run();
                    }
                }
        );
    }

    private void evictRedisCache(Long communityId) {
        if (redisTemplate != null && communityId != null) {
            try {
                redisTemplate.delete("community:modules:" + communityId);
            } catch (Exception e) {
                log.debug("Failed to evict Redis cache for community {}: {}", communityId, e.getMessage());
            }
        }
    }

    private CommunityModuleResponse toResponse(CommunityModule cm) {
        return new CommunityModuleResponse(
                cm.getId(),
                cm.getCommunity().getId(),
                cm.getModuleKey(),
                cm.getModuleLabel(),
                cm.getIsEnabled(),
                cm.getSortOrder()
        );
    }
}
