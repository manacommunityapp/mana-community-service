package com.manacommunity.api.dto;

import com.manacommunity.api.constants.ModuleConstants;

import java.util.List;
import java.util.Map;

/**
 * Canonical module catalog metadata served to Web and Mobile clients so admin toggles,
 * route guards, and alias resolution share one backend-owned source of truth.
 */
public record ModuleCatalogResponse(
    String version,
    List<ModuleConstants.ModuleCatalogDef> modules,
    Map<String, String> aliases
) {}
