package com.manacommunity.api.rbac.temporary;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.rbac.SocietyRoles;
import com.manacommunity.api.rbac.history.RoleChange.Kind;
import com.manacommunity.api.rbac.history.RoleHistoryService;
import com.manacommunity.api.repository.RolePermissionRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.service.RoleAssignmentService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.manacommunity.api.rbac.SocietyRoles.words;

/**
 * Roles held until a date. They are added to the account's own roles wherever those are read, so neither the stored
 * roles nor the permissions given to a person individually change, and access ends at the end date by itself.
 */
@Service
@RequiredArgsConstructor
public class TemporaryRoleService {

    /** How long before the end people are reminded. */
    static final int REMINDER_DAYS = 3;
    private static final String FOR_THE_PERSON = "/my-access";
    private static final String FOR_ADMINISTRATORS = "/admin/access-roles?show=people";

    private final TemporaryRoleRepository grants;
    private final AppUserRepository people;
    private final RolePermissionRepository permissionRows;
    private final SocietyRoles societyRoles;
    private final RoleAssignmentService roleAssignment;
    private final RoleHistoryService history;

    @Transactional(readOnly = true)
    public List<TemporaryRoleResponse> inSociety(AppUser admin) {
        return views(grants.findCurrent(SocietyRoles.managedBy(admin), null, LocalDateTime.now()), true);
    }

    @Transactional(readOnly = true)
    public List<TemporaryRoleResponse> mine(AppUser person) {
        return person.getCommunity() == null ? List.of()
                : views(grants.findCurrent(person.getCommunity().getId(), person.getId(), LocalDateTime.now()), false);
    }

    /** @param from the first day, or null for now */
    @Transactional
    public TemporaryRoleResponse give(AppUser admin, Long personId, String wantedRole, LocalDate from, LocalDate until) {
        Long communityId = SocietyRoles.managedBy(admin);
        AppUser person = people.findByIdWithCommunity(personId)
                .filter(found -> found.getCommunity() != null && found.getCommunity().getId().equals(communityId))
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        String role = SocietyRoles.upper(wantedRole);
        if (openGrant(communityId, personId, role).isPresent()) {
            throw new InvalidInputException("This person already has this role for a while. Change its end date instead.");
        }
        TemporaryRole grant = open(admin, person, role, from, until);
        boolean later = grant.getStartsAt().isAfter(LocalDateTime.now());
        societyRoles.tell(personId, communityId, "Temporary role", (later
                ? "You will have the role " + words(role) + " from " + words(grant.getStartsAt().toLocalDate()) + " until "
                : "You have the role " + words(role) + " until ") + words(until) + ".", FOR_THE_PERSON);
        return view(grant);
    }

    /** Gives a role that was asked for; whoever decided the request tells the person. */
    @Transactional
    public void giveOnRequest(AppUser admin, AppUser person, String role, LocalDate until) {
        Optional<TemporaryRole> held = openGrant(person.getCommunity().getId(), person.getId(), role);
        if (held.isPresent()) {
            moveEnd(held.get(), person, until);
        } else {
            open(admin, person, role, null, until);
        }
    }

    @Transactional
    public TemporaryRoleResponse changeEnd(AppUser admin, Long id, LocalDate until) {
        TemporaryRole grant = forChange(admin, id);
        AppUser person = holder(grant);
        moveEnd(grant, person, until);
        societyRoles.tell(grant.getPersonId(), grant.getCommunityId(), "Temporary role",
                "Your role " + words(grant.getRoleName()) + " now ends after " + words(until) + ".", FOR_THE_PERSON);
        return view(grant);
    }

    @Transactional
    public void end(AppUser admin, Long id) {
        TemporaryRole grant = forChange(admin, id);
        LocalDateTime now = LocalDateTime.now();
        grant.close(now);
        history.temporaryRole(Kind.TEMPORARY_ROLE_ENDED, grant.getCommunityId(), grant.getPersonId(), grant.getRoleName(), null, now);
        societyRoles.tell(grant.getPersonId(), grant.getCommunityId(), "Temporary role ended",
                "You no longer have the role " + words(grant.getRoleName()) + ".", FOR_THE_PERSON);
    }

    /** Adds the role to the account's own, which closes the grant and, like any role change, clears individual permissions. */
    @Transactional
    public void makePermanent(AppUser admin, Long id) {
        TemporaryRole grant = forChange(admin, id);
        AppUser person = holder(grant);
        requireOrdinary(grant.getRoleName(), grant.getCommunityId());
        List<String> roles = new ArrayList<>(SocietyRoles.permanentRolesOf(person));
        roles.add(grant.getRoleName());
        roleAssignment.assign(admin, person, roles);
        societyRoles.tell(grant.getPersonId(), grant.getCommunityId(), "Role made permanent",
                "You now have the role " + words(grant.getRoleName()) + " without an end date.", FOR_THE_PERSON);
    }

    // ── What happens by itself ───────────────────────────────────────────

    /** Closes a grant whose time is up. It stopped applying at its end already; this records it and tells people. */
    @Transactional
    public void closeRunOut(Long id) {
        grants.findOpenForChange(id).filter(grant -> !grant.getEndsAt().isAfter(LocalDateTime.now())).ifPresent(this::runOut);
    }

    @Transactional
    public void remind(Long id) {
        LocalDateTime now = LocalDateTime.now();
        grants.findOpenForChange(id).filter(grant -> grant.getRemindedAt() == null && grant.getEndsAt().isAfter(now)).ifPresent(grant -> {
            grant.reminded(now);
            String ends = " ends after " + words(grant.lastDay()) + ".";
            tellBoth(grant, "Temporary role ending soon", "Your role " + words(grant.getRoleName()) + ends,
                    "'s role " + words(grant.getRoleName()) + ends);
        });
    }

    private void runOut(TemporaryRole grant) {
        grant.close(LocalDateTime.now());
        history.temporaryRole(Kind.TEMPORARY_ROLE_EXPIRED, grant.getCommunityId(), grant.getPersonId(), grant.getRoleName(),
                grant.lastDay(), grant.getEndsAt());
        String ended = " ended after " + words(grant.lastDay()) + ".";
        tellBoth(grant, "Temporary role ended", "Your role " + words(grant.getRoleName()) + ended,
                "'s role " + words(grant.getRoleName()) + ended);
    }

    private void tellBoth(TemporaryRole grant, String title, String toThePerson, String aboutThePerson) {
        societyRoles.tell(grant.getPersonId(), grant.getCommunityId(), title, toThePerson, FOR_THE_PERSON);
        people.findById(grant.getPersonId()).ifPresent(person -> societyRoles.tellAdministrators(grant.getCommunityId(),
                grant.getPersonId(), title, person.getFullName() + aboutThePerson, FOR_ADMINISTRATORS));
    }

    // ── Rules ────────────────────────────────────────────────────────────

    private TemporaryRole open(AppUser admin, AppUser person, String role, LocalDate from, LocalDate until) {
        Long communityId = person.getCommunity().getId();
        if (person.isAwayFrom(communityId)) {
            throw new InvalidInputException("This account's roles are held in another community.");
        }
        if (!Boolean.TRUE.equals(person.getIsActive())) {
            throw new InvalidInputException("This person's account is switched off.");
        }
        requireOrdinary(role, communityId);
        if (SocietyRoles.permanentRolesOf(person).contains(role)) {
            throw new InvalidInputException("This person already has this role without an end date.");
        }
        LocalDate today = LocalDate.now();
        if (from != null && from.isBefore(today)) {
            throw new InvalidInputException("The first day cannot be in the past.");
        }
        requireLastDay(until, from == null ? today : from);
        LocalDateTime now = LocalDateTime.now();
        TemporaryRole grant = grants.saveAndFlush(TemporaryRole.builder().communityId(communityId).personId(person.getId()).roleName(role)
                .startsAt(from == null || from.equals(today) ? now : from.atStartOfDay())
                .endsAt(until.plusDays(1).atStartOfDay()).remindedAt(noReminderFor(until, now))
                .givenBy(admin.getId()).givenAt(now).build());
        history.temporaryRole(Kind.TEMPORARY_ROLE_GIVEN, communityId, person.getId(), role, until, now);
        return grant;
    }

    private void moveEnd(TemporaryRole grant, AppUser person, LocalDate until) {
        LocalDate start = grant.getStartsAt().toLocalDate();
        requireLastDay(until, start.isAfter(LocalDate.now()) ? start : LocalDate.now());
        requireOrdinary(grant.getRoleName(), grant.getCommunityId());
        LocalDateTime now = LocalDateTime.now();
        grant.endAfter(until, noReminderFor(until, now));
        history.temporaryRole(Kind.TEMPORARY_ROLE_CHANGED, grant.getCommunityId(), person.getId(), grant.getRoleName(), until, now);
    }

    /** Someone who has just been told an end date this near needs no reminder of it. */
    private static LocalDateTime noReminderFor(LocalDate until, LocalDateTime now) {
        return until.plusDays(1).atStartOfDay().isAfter(now.plusDays(REMINDER_DAYS)) ? null : now;
    }

    private static void requireLastDay(LocalDate until, LocalDate earliest) {
        if (until == null) {
            throw new InvalidInputException("Choose the last day of the role.");
        }
        if (until.isBefore(earliest)) {
            throw new InvalidInputException("The last day cannot be before " + words(earliest) + ".");
        }
    }

    private void requireOrdinary(String role, Long communityId) {
        if (!societyRoles.isOrdinary(role, communityId)) {
            throw new InvalidInputException("This role cannot be given for a while.");
        }
    }

    /** The open grant, unless its time is up, in which case it is closed here and now. */
    private Optional<TemporaryRole> openGrant(Long communityId, Long personId, String role) {
        Optional<TemporaryRole> found = grants.findOpenForChange(communityId, personId, role);
        if (found.isPresent() && !found.get().getEndsAt().isAfter(LocalDateTime.now())) {
            runOut(found.get());
            grants.flush();
            return Optional.empty();
        }
        return found;
    }

    private TemporaryRole forChange(AppUser admin, Long id) {
        Long communityId = SocietyRoles.managedBy(admin);
        return grants.findOpenForChange(id)
                .filter(grant -> grant.getCommunityId().equals(communityId) && grant.getEndsAt().isAfter(LocalDateTime.now()))
                .orElseThrow(() -> new ResourceNotFoundException("This temporary role has already ended"));
    }

    private AppUser holder(TemporaryRole grant) {
        return people.findByIdWithCommunity(grant.getPersonId())
                .filter(person -> person.getCommunity() != null && person.getCommunity().getId().equals(grant.getCommunityId()))
                .orElseThrow(() -> new InvalidInputException("This person is no longer in the community. End the role instead."));
    }

    // ── What is shown ────────────────────────────────────────────────────

    private TemporaryRoleResponse view(TemporaryRole grant) {
        return views(List.of(grant), true).get(0);
    }

    private List<TemporaryRoleResponse> views(List<TemporaryRole> found, boolean forAdministrators) {
        Map<Long, AppUser> named = people.findAllById(found.stream().flatMap(t -> Stream.of(t.getPersonId(), t.getGivenBy()))
                        .filter(Objects::nonNull).collect(Collectors.toSet())).stream()
                .collect(Collectors.toMap(AppUser::getId, Function.identity()));
        LocalDateTime now = LocalDateTime.now();
        return found.stream().map(t -> new TemporaryRoleResponse(t.getId(), t.getPersonId(),
                forAdministrators && named.containsKey(t.getPersonId()) ? named.get(t.getPersonId()).getFullName() : null,
                t.getRoleName(), t.getStartsAt().toLocalDate(), t.lastDay(), !t.getStartsAt().isAfter(now),
                forAdministrators && !permissionRows.findByUserId(t.getPersonId()).isEmpty(),
                SocietyRoles.nameOf(named.get(t.getGivenBy())))).toList();
    }
}
