package com.manacommunity.api.rbac.request;

import com.manacommunity.api.dto.PagedResponse;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.rbac.SocietyRoles;
import com.manacommunity.api.rbac.request.AccessRequest.Status;
import com.manacommunity.api.rbac.temporary.TemporaryRoleService;
import com.manacommunity.api.repository.RolePermissionRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.service.RoleAssignmentService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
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

    private final AccessRequestRepository requests;
    private final AppUserRepository people;
    private final RolePermissionRepository permissionRows;
    private final RoleAssignmentService roleAssignment;
    private final TemporaryRoleService temporaryRoles;
    private final SocietyRoles societyRoles;

    /** The roles this person could ask for now. */
    @Transactional(readOnly = true)
    public List<String> options(AppUser caller) {
        AppUser person = reload(caller);
        if (person.getCommunity() == null || person.isAwayFrom(person.getCommunity().getId())) {
            return List.of();
        }
        List<String> held = SocietyRoles.permanentRolesOf(person);
        return societyRoles.ordinary(person.getCommunity().getId()).filter(role -> !held.contains(role)).sorted().toList();
    }

    @Transactional
    public AccessRequestResponse ask(AppUser caller, String wantedRole, String why, LocalDate until) {
        AppUser person = reload(caller);
        if (person.getCommunity() == null) {
            throw new InvalidInputException("Join a community before asking for a role.");
        }
        Long communityId = person.getCommunity().getId();
        if (person.isAwayFrom(communityId)) {
            throw new InvalidInputException("Your roles are held in another community. Switch to it to ask for a role.");
        }
        String role = SocietyRoles.upper(wantedRole);
        String reason = text(why, "reason");
        if (reason == null) {
            throw new InvalidInputException("Say why you need this role.");
        }
        if (until != null && until.isBefore(LocalDate.now())) {
            throw new InvalidInputException("The last day cannot be in the past.");
        }
        if (SocietyRoles.permanentRolesOf(person).contains(role)) {
            throw new InvalidInputException("You already have this role.");
        }
        if (!societyRoles.isOrdinary(role, communityId)) {
            throw new InvalidInputException("This role cannot be asked for.");
        }
        if (requests.existsByCommunityIdAndPersonIdAndRoleNameAndStatus(communityId, person.getId(), role, Status.PENDING)) {
            throw new InvalidInputException("You have already asked for this role. An administrator has yet to decide.");
        }
        AccessRequest request = requests.save(AccessRequest.builder().communityId(communityId).personId(person.getId())
                .roleName(role).reason(reason).until(until).status(Status.PENDING).askedAt(LocalDateTime.now()).build());

        societyRoles.tellAdministrators(communityId, person.getId(), "Access request",
                person.getFullName() + " is asking for the role " + withEnd(role, until) + ".", "/admin/access-roles?show=requests");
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
        Page<AccessRequest> found = requests.findInSociety(SocietyRoles.managedBy(admin), openOnly,
                PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), MOST_PER_PAGE)));
        Map<Long, AppUser> named = byId(found.stream().flatMap(r -> Stream.of(r.getPersonId(), r.getDecidedBy())));
        return PagedResponse.from(found, request -> adminView(request, named));
    }

    /**
     * Gives the role on top of those the person has.
     *
     * @param until     the last day to give it for; when null, the day that was asked for
     * @param permanent true to give it without an end date although a day was asked for
     */
    @Transactional
    public AccessRequestResponse approve(AppUser admin, Long id, String note, LocalDate until, boolean permanent) {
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
        if (!societyRoles.isOrdinary(request.getRoleName(), request.getCommunityId())) {
            throw new InvalidInputException("This role no longer exists. Decline the request.");
        }
        LocalDate lastDay = permanent ? null : until != null ? until : request.getUntil();
        List<String> held = SocietyRoles.permanentRolesOf(person);
        if (held.contains(request.getRoleName())) {
            lastDay = null;
        } else if (lastDay != null) {
            temporaryRoles.giveOnRequest(admin, person, request.getRoleName(), lastDay);
        } else {
            List<String> wanted = new ArrayList<>(held);
            wanted.add(request.getRoleName());
            roleAssignment.assign(admin, person, wanted);
        }
        request.giveUntil(lastDay);
        return decided(admin, request, Status.APPROVED, text(note, "note"));
    }

    @Transactional
    public AccessRequestResponse decline(AppUser admin, Long id, String note) {
        AccessRequest request = forDecision(admin, id);
        return decided(admin, request, Status.DECLINED, text(note, "note"));
    }

    private AccessRequest forDecision(AppUser admin, Long id) {
        Long communityId = SocietyRoles.managedBy(admin);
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
        societyRoles.tell(request.getPersonId(), request.getCommunityId(), approved ? "Access approved" : "Access declined",
                (approved ? "You now have the role " + withEnd(request.getRoleName(), request.getUntil())
                        : "Your request was declined for the role " + SocietyRoles.words(request.getRoleName()))
                        + "." + (note == null ? "" : " " + note), "/my-access");
        return adminView(request, byId(Stream.of(request.getPersonId(), admin.getId())));
    }

    private static void requireOpen(AccessRequest request) {
        if (request.getStatus() != Status.PENDING) {
            throw new InvalidInputException("This request has already been closed.");
        }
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
        return new AccessRequestResponse(r.getId(), r.getRoleName(), r.getReason(), r.getStatus(), r.getUntil(), r.getAskedAt(),
                r.getPersonId(), null, List.of(), false, SocietyRoles.nameOf(r.getDecidedBy() == null ? null : named.get(r.getDecidedBy())), r.getDecidedAt(), r.getDecisionNote());
    }

    private AccessRequestResponse adminView(AccessRequest r, Map<Long, AppUser> named) {
        AppUser person = named.get(r.getPersonId());
        boolean open = r.getStatus() == Status.PENDING;
        return new AccessRequestResponse(r.getId(), r.getRoleName(), r.getReason(), r.getStatus(), r.getUntil(), r.getAskedAt(),
                r.getPersonId(), person == null ? null : person.getFullName(),
                person == null ? List.of() : currentRolesOf(person),
                open && !permissionRows.findByUserId(r.getPersonId()).isEmpty(),
                SocietyRoles.nameOf(r.getDecidedBy() == null ? null : named.get(r.getDecidedBy())), r.getDecidedAt(), r.getDecisionNote());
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

    /** Those held for a while included, as the person has them now. */
    private static List<String> currentRolesOf(AppUser person) {
        Long communityId = person.getCommunity() == null ? null : person.getCommunity().getId();
        return Stream.concat(SocietyRoles.permanentRolesOf(person).stream(), person.temporaryRolesIn(communityId).stream())
                .filter(role -> !role.equals(SocietyRoles.BASE_ROLE)).distinct().toList();
    }

    /** "Gardener until 31 January 2027" */
    private static String withEnd(String role, LocalDate until) {
        return SocietyRoles.words(role) + (until == null ? "" : " until " + SocietyRoles.words(until));
    }
}
