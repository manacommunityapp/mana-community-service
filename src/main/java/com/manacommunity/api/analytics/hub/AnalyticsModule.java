package com.manacommunity.api.analytics.hub;

import java.util.List;

/**
 * Describes one module in the Analytics Hub: who may open it and which pages it has.
 *
 * @param key         address segment, e.g. {@code helpdesk} in {@code /analytics/helpdesk/overview}
 * @param group       heading the module is listed under in the hub
 * @param scope       whose records the pages read
 * @param moduleKeys  community modules ({@code ModuleConstants}) of which one must be switched on; empty for none
 * @param permissions permissions of which one is needed; administrators always pass. Ignored for PLATFORM and PERSONAL
 */
public record AnalyticsModule(
        String key,
        String label,
        String group,
        String description,
        Scope scope,
        List<String> moduleKeys,
        List<String> permissions,
        List<Page> pages
) {
    public enum Scope {
        /** One society's records, for its administrators and the holders of the listed permissions. */
        COMMUNITY,
        /** Records across societies, for super administrators only. */
        PLATFORM,
        /** Domain-scoped operator analytics (schools, vendors, clinics, service providers, sports, HR). */
        WORKSPACE,
        /** The signed-in person's own records. */
        PERSONAL
    }

    public record Page(String key, String label, String description) {}

    public boolean hasPage(String pageKey) {
        return pages.stream().anyMatch(page -> page.key().equals(pageKey));
    }
}
