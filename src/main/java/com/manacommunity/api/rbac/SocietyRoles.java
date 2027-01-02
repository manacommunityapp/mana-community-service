package com.manacommunity.api.rbac;

import com.manacommunity.api.dto.RoleDetailsResponse;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.notification.resident.ResidentNoticeRequested;
import com.manacommunity.api.security.AccessRules;
import com.manacommunity.api.service.RolePermissionService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** What asking for a role and holding one for a while have in common. */
@Component
@RequiredArgsConstructor
public class SocietyRoles {

    public static final String BASE_ROLE = "USER";
    /** Everyone holds the base role; the others come from living or selling in the society. */
    public static final Set<String> EVERYDAY = Set.of(BASE_ROLE, "MEMBER", "RESIDENT", "OWNER", "TENANT", "VENDOR");
    private static final Set<String> RUNNING_THE_SOCIETY = Set.of("ADMIN", "SOCIETY_ADMIN", "COMMUNITY_ADMIN", "SUPER_ADMIN");
    /**
     * Never asked for and never temporary: everyone holds the base role, living here and selling here have their own
     * sign-up, and whoever runs the society is appointed for good, so that it is never left without an administrator.
     */
    private static final Set<String> APPOINTED = Stream.concat(EVERYDAY.stream(), RUNNING_THE_SOCIETY.stream())
            .collect(Collectors.toUnmodifiableSet());
    /** The roles that decide who holds which role within a society. */
    private static final List<String> ADMINISTRATORS = List.of("ADMIN", "COMMUNITY_ADMIN");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH);

    private final AppUserRepository people;
    private final RolePermissionService rolePermissions;
    private final ApplicationEventPublisher events;

    /** The society's ordinary roles, in upper case. */
    public Stream<String> ordinary(Long communityId) {
        return rolePermissions.getRoleDetails(communityId).stream().map(RoleDetailsResponse::getName)
                .filter(Objects::nonNull).map(SocietyRoles::upper)
                .filter(name -> !APPOINTED.contains(name)).distinct();
    }

    public boolean isOrdinary(String role, Long communityId) {
        return ordinary(communityId).anyMatch(role::equals);
    }

    /** Roles are managed for one society, so a platform administrator manages those of the society they are in. */
    public static Long managedBy(AppUser admin) {
        if (admin.getCommunity() == null || !AccessRules.inSociety(admin, admin.getCommunity().getId())) {
            throw new InvalidInputException("Join a community before managing its roles.");
        }
        return admin.getCommunity().getId();
    }

    public void tell(Long userId, Long communityId, String title, String body, String url) {
        events.publishEvent(new ResidentNoticeRequested(userId, communityId, title, body, url));
    }

    /** Tells the society's administrators, apart from the person it is about. */
    public void tellAdministrators(Long communityId, Long exceptId, String title, String body, String url) {
        administratorsBesides(exceptId, communityId).forEach(id -> tell(id, communityId, title, body, url));
    }

    /**
     * Whoever becomes or stops being an administrator hears of it, and so do the other administrators, because an
     * administrator can change everything in the society. Nobody is told of what they did themselves.
     *
     * @param before the roles the person held until now
     */
    public void tellOfAdministratorChange(AppUser admin, AppUser person, Collection<String> before) {
        boolean was = before.stream().anyMatch(SocietyRoles::runsTheSociety);
        boolean is = permanentRolesOf(person).stream().anyMatch(SocietyRoles::runsTheSociety);
        if (was == is || person.getCommunity() == null) {
            return;
        }
        Long communityId = person.getCommunity().getId();
        String title = is ? "New administrator" : "Administrator removed";
        String change = is ? " now an administrator of your community." : " no longer an administrator of your community.";
        if (!person.getId().equals(admin.getId())) {
            tell(person.getId(), communityId, title, "You are" + change, "/my-access");
        }
        administratorsBesides(person.getId(), communityId).filter(id -> !id.equals(admin.getId())).forEach(id -> tell(id, communityId,
                title, person.getFullName() + " is" + change + " Changed by " + nameOf(admin) + ".", "/admin/access-roles?show=people"));
    }

    public boolean hasAdministratorBesides(Long personId, Long communityId) {
        return administratorsBesides(personId, communityId).findAny().isPresent();
    }

    private Stream<Long> administratorsBesides(Long exceptId, Long communityId) {
        return ADMINISTRATORS.stream().flatMap(role -> people.findActiveStaffToAlert(communityId, role).stream())
                .map(AppUser::getId).filter(id -> !id.equals(exceptId)).distinct();
    }

    public static boolean runsTheSociety(String role) {
        return RUNNING_THE_SOCIETY.contains(role);
    }

    /** The roles stored on the account, without those held for a while. */
    public static List<String> permanentRolesOf(AppUser person) {
        return person.accountRole() == null ? List.of() : Arrays.stream(person.accountRole().split(","))
                .map(SocietyRoles::upper).filter(role -> !role.isEmpty()).distinct().toList();
    }

    /** A person from outside the society is the platform's, and is not named to it. */
    public static String nameOf(AppUser person) {
        return person == null ? null : AccessRules.isPlatformAdmin(person) ? "Platform administrator" : person.getFullName();
    }

    public static String upper(String role) {
        return role == null ? "" : role.trim().toUpperCase(Locale.ROOT);
    }

    /** SPORTS_ADMIN reads as "Sports admin". */
    public static String words(String role) {
        String lower = role.replace('_', ' ').toLowerCase(Locale.ROOT);
        return Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
    }

    /** 31 January 2027 */
    public static String words(LocalDate day) {
        return DAY.format(day);
    }
}
