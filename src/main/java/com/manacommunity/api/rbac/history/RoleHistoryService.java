package com.manacommunity.api.rbac.history;

import com.manacommunity.api.dto.PagedResponse;
import com.manacommunity.api.rbac.history.RoleChange.Kind;
import com.manacommunity.api.security.AccessRules;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** The history of a society's roles. A change is saved together with its record, or not at all. */
@Service
@RequiredArgsConstructor
public class RoleHistoryService {

    private static final int MOST_PER_PAGE = 100;
    /** Everyone holds it, so gaining or losing it says nothing. */
    private static final String BASE_ROLE = "USER";

    private final RoleChangeRepository changes;
    private final AppUserRepository people;

    @Transactional
    public void roleCreated(Long communityId, String role) {
        save(Kind.ROLE_CREATED, communityId, role, null, List.of(), List.of());
    }

    @Transactional
    public void roleDeleted(Long communityId, String role, Collection<String> permissions) {
        save(Kind.ROLE_DELETED, communityId, role, null, permissions, List.of());
    }

    @Transactional
    public void permissionsChanged(Long communityId, String role, Collection<String> before, Collection<String> after) {
        saveIfDifferent(Kind.PERMISSIONS_CHANGED, communityId, role, null, before, after);
    }

    @Transactional
    public void permissionsReset(Long communityId, String role, Collection<String> before, Collection<String> after) {
        save(Kind.PERMISSIONS_RESET, communityId, role, null, before, after);
    }

    /** @param before role names, separated by commas */
    @Transactional
    public void personRolesChanged(AppUser person, String before, String after) {
        saveIfDifferent(Kind.PERSON_ROLES_CHANGED, societyOf(person), null, person.getId(), roleNames(before), roleNames(after));
    }

    @Transactional
    public void personPermissionsChanged(AppUser person, Collection<String> before, Collection<String> after) {
        saveIfDifferent(Kind.PERSON_PERMISSIONS_CHANGED, societyOf(person), null, person.getId(), before, after);
    }

    /** @param until the last day, or null when it was ended by hand */
    @Transactional
    public void temporaryRole(Kind kind, Long communityId, Long personId, String role, LocalDate until, LocalDateTime when) {
        changes.save(RoleChange.builder().kind(kind).communityId(communityId).personId(personId).roleName(role)
                .until(until).changedBy(signedIn()).changedAt(when).build());
    }

    /** @param communityId null for the shared templates */
    @Transactional(readOnly = true)
    public PagedResponse<RoleChangeResponse> list(Long communityId, String role, Long personId, int page, int size) {
        String name = role == null || role.isBlank() ? null : role.trim().toUpperCase(Locale.ROOT);
        Page<RoleChange> found = changes.find(communityId, name, "\n" + name + "\n", personId,
                PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), MOST_PER_PAGE)));
        Map<Long, AppUser> named = people.findAllById(found.stream()
                        .flatMap(c -> Stream.of(c.getPersonId(), c.getChangedBy()).filter(Objects::nonNull))
                        .collect(Collectors.toSet())).stream()
                .collect(Collectors.toMap(AppUser::getId, Function.identity()));
        return PagedResponse.from(found, c -> new RoleChangeResponse(c.getId(), c.getKind(), c.getRoleName(), c.getPersonId(),
                nameOf(named.get(c.getPersonId())), names(c.getAdded()), names(c.getRemoved()), c.getUntil(),
                changedBy(named.get(c.getChangedBy()), communityId), c.getChangedAt()));
    }

    /** A society is told that the platform's staff made a change, not which of them. */
    private static String changedBy(AppUser actor, Long communityId) {
        return communityId != null && AccessRules.isPlatformAdmin(actor) ? "Platform administrator" : nameOf(actor);
    }

    private static String nameOf(AppUser person) {
        return person == null ? null : person.getFullName();
    }

    private static Long societyOf(AppUser person) {
        return person.getCommunity() == null ? null : person.getCommunity().getId();
    }

    private void saveIfDifferent(Kind kind, Long communityId, String role, Long personId,
                                 Collection<String> before, Collection<String> after) {
        if (!new TreeSet<>(before).equals(new TreeSet<>(after))) {
            save(kind, communityId, role, personId, before, after);
        }
    }

    private void save(Kind kind, Long communityId, String role, Long personId,
                      Collection<String> before, Collection<String> after) {
        changes.save(RoleChange.builder()
                .kind(kind).communityId(communityId).personId(personId)
                .roleName(role == null ? null : role.trim().toUpperCase(Locale.ROOT))
                .added(lines(after, before)).removed(lines(before, after))
                .changedBy(signedIn()).changedAt(LocalDateTime.now())
                .build());
    }

    /** Those in the first that are not in the second. */
    private static String lines(Collection<String> names, Collection<String> without) {
        TreeSet<String> left = new TreeSet<>(names);
        without.forEach(left::remove);
        return left.isEmpty() ? null : "\n" + String.join("\n", left) + "\n";
    }

    private static List<String> names(String lines) {
        return lines == null ? List.of() : lines.strip().lines().toList();
    }

    private static List<String> roleNames(String joined) {
        return joined == null ? List.of() : Arrays.stream(joined.split(","))
                .map(name -> name.trim().toUpperCase(Locale.ROOT))
                .filter(name -> !name.isEmpty() && !name.equals(BASE_ROLE))
                .toList();
    }

    private static Long signedIn() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getPrincipal() instanceof UserPrincipal user ? user.getId() : null;
    }
}
