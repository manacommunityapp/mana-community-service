package com.manacommunity.api.dto;

import com.manacommunity.api.constants.PermissionCatalogue;

import java.util.List;

/** A module's permissions. {@code enabled} is false when the society has the module switched off, so they do nothing. */
public record PermissionModuleResponse(String key, String label, boolean enabled,
                                       List<PermissionCatalogue.Permission> permissions) {
}
