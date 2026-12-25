package com.manacommunity.api.analytics.hub;

import com.manacommunity.api.constants.ModuleConstants;
import com.manacommunity.api.service.CommunityModuleService;
import com.manacommunity.api.service.PermissionCheckService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Lists the analytics pages a person may open, and builds them. */
@Service
public class AnalyticsHubService {

    private static final int DEFAULT_DAYS = 30;

    private final Map<String, AnalyticsProvider> providers;
    private final PermissionCheckService permissions;
    private final CommunityModuleService communityModules;
    private final LoggedInUserService loggedInUserService;

    public AnalyticsHubService(List<AnalyticsProvider> providers, PermissionCheckService permissions,
                               CommunityModuleService communityModules, LoggedInUserService loggedInUserService) {
        this.providers = providers.stream()
                .collect(Collectors.toMap(provider -> provider.module().key(), Function.identity()));
        this.permissions = permissions;
        this.communityModules = communityModules;
        this.loggedInUserService = loggedInUserService;
    }

    @Transactional
    public List<AnalyticsModule> modulesFor(UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Collection<String> enabled = enabledModules(user);
        return providers.values().stream()
                .filter(provider -> mayOpen(provider, principal, user, enabled))
                .map(AnalyticsProvider::module)
                .sorted(Comparator.comparing(AnalyticsModule::group).thenComparing(AnalyticsModule::label))
                .toList();
    }

    @Transactional(readOnly = true, timeout = 30)
    public AnalyticsReport report(UserPrincipal principal, String moduleKey, String page, LocalDate from,
                                  LocalDate to) {
        AnalyticsProvider provider = providers.get(moduleKey);
        if (provider == null || !provider.module().hasPage(page)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No such analytics page");
        }
        AppUser user = loggedInUserService.resolve(principal);
        AnalyticsModule module = provider.module();
        if (!mayOpen(provider, principal, user, enabledModules(user))) {
            throw new AccessDeniedException("You do not have access to these analytics");
        }
        Long communityId = module.scope() == AnalyticsModule.Scope.PLATFORM ? null : communityOf(user);
        AnalyticsQuery query = period(communityId, user.getId(), from, to);
        AnalyticsReport.Builder report = new AnalyticsReport.Builder();
        provider.build(page, query, report);
        return report.build(moduleKey, page, query);
    }

    private boolean mayOpen(AnalyticsProvider provider, UserPrincipal principal, AppUser user,
                            Collection<String> enabled) {
        AnalyticsModule module = provider.module();
        if (module.scope() == AnalyticsModule.Scope.PLATFORM) {
            return user.hasRole("SUPER_ADMIN");
        }
        if (module.scope() == AnalyticsModule.Scope.WORKSPACE) {
            return provider.canAccess(principal, user);
        }
        if (module.scope() == AnalyticsModule.Scope.PERSONAL) {
            boolean moduleOn = module.moduleKeys().isEmpty()
                    || (communityOf(user) != null && module.moduleKeys().stream()
                    .map(ModuleConstants::resolveCanonicalKey).anyMatch(enabled::contains));
            return user.getId() != null && moduleOn;
        }
        if (communityOf(user) == null) {
            return false;
        }
        boolean moduleOn = module.moduleKeys().isEmpty() || module.moduleKeys().stream()
                .map(ModuleConstants::resolveCanonicalKey).anyMatch(enabled::contains);
        return moduleOn && permissions.hasAnyPermission(principal, module.permissions().toArray(String[]::new));
    }

    private Collection<String> enabledModules(AppUser user) {
        Long communityId = communityOf(user);
        return communityId == null ? List.of() : communityModules.getEnabledModuleKeys(communityId);
    }

    private static Long communityOf(AppUser user) {
        return user.getCommunity() == null ? null : user.getCommunity().getId();
    }

    private static AnalyticsQuery period(Long communityId, Long userId, LocalDate from, LocalDate to) {
        LocalDate end = to != null ? to : LocalDate.now();
        LocalDate start = from != null ? from : end.minusDays(DEFAULT_DAYS - 1L);
        AnalyticsQuery query = new AnalyticsQuery(communityId, userId, start, end);
        if (start.isAfter(end) || query.days() > AnalyticsQuery.MAX_DAYS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Choose a period of 1 to " + AnalyticsQuery.MAX_DAYS + " days");
        }
        return query;
    }
}
