package com.manacommunity.api.rbac.request;

import com.manacommunity.api.dto.PagedResponse;
import com.manacommunity.api.dto.RoleDetailsResponse;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.notification.resident.ResidentNoticeRequested;
import com.manacommunity.api.rbac.request.AccessRequest.Status;
import com.manacommunity.api.repository.RolePermissionRepository;
import com.manacommunity.api.security.AccessRules;
import com.manacommunity.api.service.RolePermissionService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.service.RoleAssignmentService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** People ask for a role in their own society; its administrators decide. */
@Service
@RequiredArgsConstructor
public class AccessRequestService {

    private static final int MOST_PER_PAGE = 100;
    private static final int LONGEST_TEXT = 500;
    private static final String BASE_ROLE = "USER";
    /**
     * Never offered: everyone holds the base role, living here and selling here have their own sign-up, and whoever
     * runs the society is appointed, not self-nominated.
     */
    private static final Set<String> NOT_ON_REQUEST = Set.of(BASE_ROLE, "MEMBER", "RESIDENT", "OWNER", "TENANT", "VENDOR",
            "ADMIN", "SOCIETY_ADMIN", "COMMUNITY_ADMIN", "SUPER_ADMIN");
    /** The roles that may decide a request within a society. */
    private static final List<String> DECIDES = List.of("ADMIN", "COMMUNITY_ADMIN");

    private final AccessRequestRepository requests;
    private final AppUserRepository people;
    private final RolePermissionService rolePermissions;
    private final RolePermissionRepository permissionRows;
    private final RoleAssignmentService roleAssignment;
    private final ApplicationEventPublisher events;

    /** The roles this person could ask for now. */
    @Transactional(readOnly = true)
    public List<String> options(AppUser caller) {
        AppUser person = reload(caller);
        if (person.getCommunity() == null || person.isAwayFrom(person.getCommunity().getId())) {
            return List.of();
        }
        List<String> held = rolesOf(person);
        return offered(person.getCommunity().getId()).filter(role -> !held.contains(role)).sorted().toList();
    }

    @Transactional
    public AccessRequestResponse ask(AppUser caller, String wantedRole, String why) {
        AppUser person = reload(caller);
        if (person.getCommunity() == null) {
            throw new InvalidInputException("Join a community before asking for a role.");
        }
        Long communityId = person.getCommunity().getId();
        if (person.isAwayFrom(communityId)) {
            throw new InvalidInputException("Your roles are held in another community. Switch to it to ask for a role.");
        }
        String role = wantedRole == null ? "" : wantedRole.trim().toUpperCase(Locale.ROOT);
        String reason = text(why, "reason");
        if (reason == null) {
            throw new InvalidInputException("Say why you need this role.");
        }
        if (rolesOf(person).contains(role)) {
            throw new InvalidInputException("You already have this role.");
        }
        if (offered(communityId).noneMatch(role::equals)) {
            throw new InvalidInputException("This role cannot be asked for.");
        }
        if (requests.existsByCommunityIdAndPersonIdAndRoleNameAndStatus(communityId, person.getId(), role, Status.PENDING)) {
            throw new InvalidInputException("You have already asked for this role. An administrator has yet to decide.");
        }
        AccessRequest request = requests.save(AccessRequest.builder().communityId(communityId).personId(person.getId())
                .roleName(role).reason(reason).status(Status.PENDING).askedAt(LocalDateTime.now()).build());

        DECIDES.stream().flatMap(admin -> people.findActiveStaffToAlert(communityId, admin).stream())
                .map(AppUser::getId).filter(id -> !id.equals(person.getId())).distinct()
                .forEach(id -> notice(id, communityId, "Access request",
                        person.getFullName() + " is asking for the role " + words(role) + ".", "/admin/access-roles?show=requests"));
        return ownView(request, Map.of());
    }

    @Transactional(readOnly = true)
    public List<AccessRequestResponse> mine(AppUser caller) {
        AppUser person = reload(caller);
        if (person.getCommunity() == null) {
            return List.of();
        }
        List<AccessRequest> found = requests.findTop50ByCommunityIdAndPersonIdOrderByAskedAtDescIdDesc(
                person.getCommunity().getId(), person.getId());
        Map<Long, AppUser> deciders = byId(found.stream().map(AccessRequest::getDecidedBy));
        return found.stream().map(request -> ownView(request, deciders)).toList();
    }

    @Transactional
    public AccessRequestResponse withdraw(AppUser caller, Long id) {
        AccessRequest request = requests.findForDecision(id).filter(r -> r.getPersonId().equals(caller.getId()))
                .orElseThrow(() -> new ResourceNotFoundException("Access request not found"));
        requireOpen(request);
        request.close(Status.WITHDRAWN, caller.getId(), null);
        return ownView(request, Map.of());
    }

    @Transactional(readOnly = true)
    public PagedResponse<AccessRequestResponse> inSociety(AppUser admin, boolean openOnly, int page, int size) {
        Page<AccessRequest> found = requests.findInSociety(societyOf(admin), openOnly,
                PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), MOST_PER_PAGE)));
        Map<Long, AppUser> named = byId(found.stream().flatMap(r -> Stream.of(r.getPersonId(), r.getDecidedBy())));
        return PagedResponse.from(found, request -> adminView(request, named));
    }

    /** Gives the role on top of those the person has. */
    @Transactional
    public AccessRequestResponse approve(AppUser admin, Long id, String note) {
        AccessRequest request = forDecision(admin, id);
        AppUser person = people.findById(request.getPersonId())
                .orElseThrow(() -> new InvalidInputException("This person's account is gone. Decline the request."));
        if (!Boolean.TRUE.equals(person.getIsActive())) {
            throw new InvalidInputException("This person's account is switched off. Decline the request.");
        }
        if (person.getCommunity() == null || !request.getCommunityId().equals(person.getCommunity().getId())) {
            throw new InvalidInputException("This person is no longer in the community. Decline the request.");
        }
        // Checked again, because the role may have been deleted since; assigning it would bring back an empty one.
        if (offered(request.getCommunityId()).noneMatch(request.getRoleName()::equals)) {
            throw new InvalidInputException("This role no longer exists. Decline the request.");
        }
        List<String> held = rolesOf(person);
        if (!held.contains(request.getRoleName())) {
            List<String> wanted = new ArrayList<>(held);
            wanted.add(request.getRoleName());
            roleAssignment.assign(admin, person, wanted);
        }
        return decided(admin, request, Status.APPROVED, text(note, "note"));
    }

    @Transactional
    public AccessRequestResponse decline(AppUser admin, Long id, String note) {
        AccessRequest request = forDecision(admin, id);
        return decided(admin, request, Status.DECLINED, text(note, "note"));
    }

    private AccessRequest forDecision(AppUser admin, Long id) {
        Long communityId = societyOf(admin);
        AccessRequest request = requests.findForDecision(id).filter(r -> r.getCommunityId().equals(communityId))
                .orElseThrow(() -> new ResourceNotFoundException("Access request not found"));
        requireOpen(request);
        if (request.getPersonId().equals(admin.getId())) {
            throw new InvalidInputException("Another administrator has to decide your own request.");
        }
        return request;
    }

    private AccessRequestResponse decided(AppUser admin, AccessRequest request, Status outcome, String note) {
        request.close(outcome, admin.getId(), note);
        // Giving the role empties the persistence context, so the request is no longer tracked and must be saved.
        requests.saveAndFlush(request);
        boolean approved = outcome == Status.APPROVED;
        notice(request.getPersonId(), request.getCommunityId(), approved ? "Access approved" : "Access declined",
                (approved ? "You now have the role " : "Your request was declined for the role ") + words(request.getRoleName())
                        + "." + (note == null ? "" : " " + note), "/my-access");
        return adminView(request, byId(Stream.of(request.getPersonId(), admin.getId())));
    }

    private static void requireOpen(AccessRequest request) {
        if (request.getStatus() != Status.PENDING) {
            throw new InvalidInputException("This request has already been closed.");
        }
    }

    /** Requests belong to one society, so a platform administrator sees those of the society they are in. */
    private static Long societyOf(AppUser admin) {
        if (admin.getCommunity() == null || !AccessRules.inSociety(admin, admin.getCommunity().getId())) {
            throw new InvalidInputException("Join a community before managing its access requests.");
        }
        return admin.getCommunity().getId();
    }

    private Stream<String> offered(Long communityId) {
        return rolePermissions.getRoleDetails(communityId).stream().map(RoleDetailsResponse::getName)
                .filter(Objects::nonNull).map(name -> name.trim().toUpperCase(Locale.ROOT))
                .filter(name -> !NOT_ON_REQUEST.contains(name)).distinct();
    }

    private AppUser reload(AppUser caller) {
        return people.findByIdWithCommunity(caller.getId()).orElseThrow(() -> new ResourceNotFoundException("User not found"));
    }

    private Map<Long, AppUser> byId(Stream<Long> ids) {
        Set<Long> wanted = ids.filter(Objects::nonNull).collect(Collectors.toSet());
        return wanted.isEmpty() ? Map.of()
                : people.findAllById(wanted).stream().collect(Collectors.toMap(AppUser::getId, Function.identity()));
    }

    private AccessRequestResponse ownView(AccessRequest r, Map<Long, AppUser> named) {
        return new AccessRequestResponse(r.getId(), r.getRoleName(), r.getReason(), r.getStatus(), r.getAskedAt(),
                r.getPersonId(), null, List.of(), false, nameOf(r.getDecidedBy(), named), r.getDecidedAt(), r.getDecisionNote());
    }

    private AccessRequestResponse adminView(AccessRequest r, Map<Long, AppUser> named) {
        AppUser person = named.get(r.getPersonId());
        boolean open = r.getStatus() == Status.PENDING;
        return new AccessRequestResponse(r.getId(), r.getRoleName(), r.getReason(), r.getStatus(), r.getAskedAt(),
                r.getPersonId(), person == null ? null : person.getFullName(),
                person == null ? List.of() : rolesOf(person).stream().filter(role -> !role.equals(BASE_ROLE)).toList(),
                open && !permissionRows.findByUserId(r.getPersonId()).isEmpty(),
                nameOf(r.getDecidedBy(), named), r.getDecidedAt(), r.getDecisionNote());
    }

    /** A person from outside the society is the platform's, and is not named to it. */
    private static String nameOf(Long id, Map<Long, AppUser> named) {
        AppUser person = id == null ? null : named.get(id);
        return person == null ? null : AccessRules.isPlatformAdmin(person) ? "Platform administrator" : person.getFullName();
    }

    private static List<String> rolesOf(AppUser person) {
        return person.accountRole() == null ? List.of() : Arrays.stream(person.accountRole().split(","))
                .map(role -> role.trim().toUpperCase(Locale.ROOT)).filter(role -> !role.isEmpty()).distinct().toList();
    }

    private static String text(String value, String what) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.length() > LONGEST_TEXT) {
            throw new InvalidInputException("Keep the " + what + " under " + LONGEST_TEXT + " characters.");
        }
        return trimmed;
    }

    /** SPORTS_ADMIN reads as "Sports admin". */
    private static String words(String role) {
        String lower = role.replace('_', ' ').toLowerCase(Locale.ROOT);
        return Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
    }

    private void notice(Long userId, Long communityId, String title, String body, String url) {
        events.publishEvent(new ResidentNoticeRequested(userId, communityId, title, body, url));
    }
}
