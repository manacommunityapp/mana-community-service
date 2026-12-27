package com.manacommunity.api.rbac.review;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.model.RolePermission;
import com.manacommunity.api.rbac.SocietyRoles;
import com.manacommunity.api.rbac.review.AccessReviewItem.Decision;
import com.manacommunity.api.repository.RolePermissionRepository;
import com.manacommunity.api.security.AccessRules;
import com.manacommunity.api.service.RolePermissionService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.service.RoleAssignmentService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.manacommunity.api.rbac.SocietyRoles.words;

/**
 * Going through who holds which role in a society. A review lists the roles held for good, beyond those that come from
 * living or selling there, and the permissions given to people individually. Only an administrator's decision takes
 * something away: what nobody decides stays as it is.
 */
@Service
@RequiredArgsConstructor
public class AccessReviewService {

    static final int REMINDER_DAYS = 3;
    private static final int USUAL_DAYS = 14;
    private static final int LONGEST_DAYS = 90;
    private static final Set<Integer> MONTHS = Set.of(3, 6, 12);
    private static final String PAGE = "/admin/access-roles?show=reviews";

    private final AccessReviewRepository reviews;
    private final AccessReviewItemRepository items;
    private final AccessReviewScheduleRepository schedules;
    private final AppUserRepository people;
    private final RolePermissionRepository permissionRows;
    private final RolePermissionService rolePermissions;
    private final RoleAssignmentService roleAssignment;
    private final SocietyRoles societyRoles;

    @Transactional(readOnly = true)
    public AccessReviewOverview overview(AppUser admin) {
        return overviewOf(SocietyRoles.managedBy(admin));
    }

    /** @param dueOn the last day to decide, or null for two weeks from now */
    @Transactional
    public AccessReviewOverview start(AppUser admin, LocalDate dueOn) {
        Long communityId = SocietyRoles.managedBy(admin);
        LocalDate today = LocalDate.now();
        LocalDate due = dueOn == null ? today.plusDays(USUAL_DAYS) : dueOn;
        if (due.isBefore(today) || due.isAfter(today.plusDays(LONGEST_DAYS))) {
            throw new InvalidInputException("Choose a last day within the next " + LONGEST_DAYS + " days.");
        }
        if (reviews.existsByCommunityIdAndFinishedAtIsNull(communityId)) {
            throw new InvalidInputException("An access review is already open.");
        }
        if (!open(communityId, admin.getId(), due)) {
            throw new InvalidInputException("Nobody in the community holds a role that needs a review.");
        }
        schedules.findById(communityId).ifPresent(schedule -> schedule.countFrom(today));
        return overviewOf(communityId);
    }

    /** @param everyMonths null for no reviews by themselves */
    @Transactional
    public AccessReviewOverview schedule(AppUser admin, Integer everyMonths) {
        Long communityId = SocietyRoles.managedBy(admin);
        if (everyMonths == null) {
            schedules.deleteById(communityId);
        } else if (MONTHS.contains(everyMonths)) {
            schedules.save(new AccessReviewSchedule(communityId, everyMonths, LocalDate.now().plusMonths(everyMonths)));
        } else {
            throw new InvalidInputException("Reviews can start by themselves every 3, 6 or 12 months.");
        }
        return overviewOf(communityId);
    }

    @Transactional(readOnly = true)
    public List<AccessReviewItemResponse> items(AppUser admin, Long reviewId) {
        Long communityId = SocietyRoles.managedBy(admin);
        AccessReview review = reviews.findById(reviewId).filter(found -> found.getCommunityId().equals(communityId))
                .orElseThrow(AccessReviewService::notFound);
        List<AccessReviewItem> found = items.findByReviewIdIn(List.of(review.getId()));
        Map<Long, AppUser> named = byId(found.stream().flatMap(item -> Stream.of(item.getPersonId(), item.getDecidedBy())));
        Map<Long, List<String>> own = ownPermissions(found.stream().map(AccessReviewItem::getPersonId).toList());
        return found.stream().map(item -> view(item, communityId, admin, named, own))
                .sorted(Comparator.comparing(AccessReviewItemResponse::personName, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER))
                        .thenComparing(AccessReviewItemResponse::personId)
                        .thenComparing(AccessReviewItemResponse::role, Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
    }

    /** All of them or, when one is refused, none. */
    @Transactional
    public AccessReviewOverview decide(AppUser admin, Long reviewId, Collection<Long> itemIds, boolean keep) {
        AccessReview review = forChange(admin, reviewId);
        Set<Long> wanted = itemIds == null ? Set.of() : itemIds.stream().filter(Objects::nonNull).collect(Collectors.toSet());
        List<AccessReviewItem> chosen = items.findAllById(wanted).stream()
                .filter(item -> item.getReviewId().equals(review.getId())).toList();
        if (chosen.isEmpty() || chosen.size() != wanted.size()) {
            throw new ResourceNotFoundException("This is not part of the review");
        }
        for (AccessReviewItem item : chosen) {
            if (item.getPersonId().equals(admin.getId())) {
                throw new InvalidInputException("Another administrator has to decide your own access.");
            }
            if (item.getDecision() == Decision.REMOVE || item.getDecision() == Decision.GONE) {
                throw new InvalidInputException("This has already been taken away.");
            }
            // Read afresh each time, as taking one thing away can end another, and empties the persistence context.
            AppUser person = people.findByIdWithCommunity(item.getPersonId()).orElse(null);
            Decision outcome = !holds(person, item, review.getCommunityId()) ? Decision.GONE : keep ? Decision.KEEP : Decision.REMOVE;
            if (outcome == Decision.REMOVE) {
                remove(admin, person, item, review.getCommunityId());
            }
            item.decide(outcome, admin.getId(), LocalDateTime.now());
            items.saveAndFlush(item);
        }
        if (stillOpen(review).isEmpty()) {
            end(review, admin);
        }
        return overviewOf(review.getCommunityId());
    }

    /** Ends the review. What nobody decided stays as it is. */
    @Transactional
    public AccessReviewOverview finish(AppUser admin, Long reviewId) {
        AccessReview review = forChange(admin, reviewId);
        end(review, admin);
        return overviewOf(review.getCommunityId());
    }

    // ── What happens by itself ───────────────────────────────────────────

    @Transactional
    public void startScheduled(Long communityId) {
        LocalDate today = LocalDate.now();
        schedules.findById(communityId).filter(schedule -> !schedule.getNextOn().isAfter(today)).ifPresent(schedule -> {
            // One that is still open counts as this one.
            if (!reviews.existsByCommunityIdAndFinishedAtIsNull(communityId)) {
                open(communityId, null, today.plusDays(USUAL_DAYS));
            }
            schedule.countFrom(today);
        });
    }

    @Transactional
    public void remind(Long reviewId) {
        LocalDate today = LocalDate.now();
        reviews.findForChange(reviewId).filter(AccessReview::isOpen).ifPresent(review -> {
            boolean late = review.getDueOn().isBefore(today);
            if (review.getReminders() >= (late ? 2 : 1)) {
                return;
            }
            review.reminded(late ? 2 : 1);
            int left = stillOpen(review).size();
            societyRoles.tellAdministrators(review.getCommunityId(), null, "Access review",
                    (late ? "The access review was due on " : "The access review is due on ") + words(review.getDueOn()) + ", with "
                            + left + (left == 1 ? " decision" : " decisions") + " left.", PAGE);
        });
    }

    // ── Rules ────────────────────────────────────────────────────────────

    /** @return false when there is nothing to review */
    private boolean open(Long communityId, Long startedBy, LocalDate due) {
        List<AppUser> holders = people.findHoldersToReview(communityId, everydayRoleTexts()).stream()
                .filter(person -> !AccessRules.isPlatformAdmin(person)).toList();
        Map<Long, List<String>> own = ownPermissions(holders.stream().map(AppUser::getId).toList());
        List<AccessReviewItem.AccessReviewItemBuilder> found = new ArrayList<>();
        for (AppUser person : holders) {
            reviewedRolesOf(person).forEach(role -> found.add(AccessReviewItem.builder().personId(person.getId()).roleName(role)));
            if (own.containsKey(person.getId())) {
                found.add(AccessReviewItem.builder().personId(person.getId()));
            }
        }
        if (found.isEmpty()) {
            return false;
        }
        LocalDate today = LocalDate.now();
        AccessReview review = reviews.saveAndFlush(AccessReview.builder().communityId(communityId).startedBy(startedBy)
                .startedAt(LocalDateTime.now()).dueOn(due)
                // Someone who has just been told a due day this near needs no reminder of it.
                .reminders(due.isAfter(today.plusDays(REMINDER_DAYS)) ? 0 : 1).build());
        items.saveAll(found.stream().map(item -> item.reviewId(review.getId()).build()).toList());
        societyRoles.tellAdministrators(communityId, startedBy, "Access review",
                "An access review has started. Decide by " + words(due) + " who keeps their role.", PAGE);
        return true;
    }

    private void remove(AppUser admin, AppUser person, AccessReviewItem item, Long communityId) {
        if (person.getCommunity() == null || !communityId.equals(person.getCommunity().getId())) {
            throw new InvalidInputException(person.getFullName()
                    + " is using another community at the moment, so their access here cannot be changed now.");
        }
        String role = item.getRoleName();
        if (role == null) {
            rolePermissions.updateUserPermissions(person.getId(), person.accountRole(), List.of(), communityId);
            societyRoles.tell(person.getId(), communityId, "Access changed",
                    "The permissions given to you individually were removed. You keep what your roles allow.", "/my-access");
            return;
        }
        if (SocietyRoles.runsTheSociety(role) && !societyRoles.hasAdministratorBesides(person.getId(), communityId)) {
            throw new InvalidInputException(person.getFullName() + " is the community's only administrator. Appoint another one first.");
        }
        List<String> left = SocietyRoles.permanentRolesOf(person).stream().filter(held -> !held.equals(role)).toList();
        roleAssignment.assign(admin, person, left.isEmpty() ? List.of(SocietyRoles.BASE_ROLE) : left);
        societyRoles.tell(person.getId(), communityId, "Access changed", "You no longer have the role " + words(role) + ".", "/my-access");
    }

    private void end(AccessReview review, AppUser admin) {
        LocalDateTime now = LocalDateTime.now();
        List<AccessReviewItem> undecided = undecided(review);
        Set<Long> open = stillOpen(review).stream().map(AccessReviewItem::getId).collect(Collectors.toSet());
        List<AccessReviewItem> gone = undecided.stream().filter(item -> !open.contains(item.getId())).toList();
        gone.forEach(item -> item.decide(Decision.GONE, null, now));
        items.saveAll(gone);
        review.finish(admin.getId(), now);
        reviews.saveAndFlush(review);
        AccessReviewOverview.Summary result = summary(review, items.findByReviewIdIn(List.of(review.getId())), Set.of(), Map.of());
        societyRoles.tellAdministrators(review.getCommunityId(), admin.getId(), "Access review finished",
                result.kept() + " kept, " + result.removed() + " removed"
                        + (result.open() == 0 ? "." : ", " + result.open() + " not decided and left as they were."), PAGE);
    }

    private AccessReview forChange(AppUser admin, Long id) {
        Long communityId = SocietyRoles.managedBy(admin);
        AccessReview review = reviews.findForChange(id).filter(found -> found.getCommunityId().equals(communityId))
                .orElseThrow(AccessReviewService::notFound);
        if (!review.isOpen()) {
            throw new InvalidInputException("This review is finished.");
        }
        return review;
    }

    private static ResourceNotFoundException notFound() {
        return new ResourceNotFoundException("Access review not found");
    }

    private List<AccessReviewItem> undecided(AccessReview review) {
        return items.findByReviewIdIn(List.of(review.getId())).stream().filter(item -> item.getDecision() == null).toList();
    }

    /** Undecided, and still held. */
    private List<AccessReviewItem> stillOpen(AccessReview review) {
        List<AccessReviewItem> undecided = undecided(review);
        Map<Long, AppUser> holders = byId(undecided.stream().map(AccessReviewItem::getPersonId));
        Map<Long, List<String>> own = ownPermissions(holders.keySet());
        return undecided.stream().filter(item -> holds(holders.get(item.getPersonId()), item, review.getCommunityId(), own)).toList();
    }

    private boolean holds(AppUser person, AccessReviewItem item, Long communityId) {
        return holds(person, item, communityId, person == null ? Map.of() : ownPermissions(List.of(person.getId())));
    }

    private static boolean holds(AppUser person, AccessReviewItem item, Long communityId, Map<Long, List<String>> own) {
        if (person == null || !communityId.equals(rolesHeldIn(person))) {
            return false;
        }
        return item.getRoleName() == null ? own.containsKey(person.getId())
                : SocietyRoles.permanentRolesOf(person).contains(item.getRoleName());
    }

    /** The account keeps its roles in one society, also while the person is looking at another. */
    private static Long rolesHeldIn(AppUser person) {
        return person.getRoleCommunityId() != null ? person.getRoleCommunityId()
                : person.getCommunity() == null ? null : person.getCommunity().getId();
    }

    private static List<String> reviewedRolesOf(AppUser person) {
        return SocietyRoles.permanentRolesOf(person).stream().filter(role -> !SocietyRoles.EVERYDAY.contains(role)).toList();
    }

    /** The role texts of accounts with nothing to review, which are most of them, so that they are not even loaded. */
    private static List<String> everydayRoleTexts() {
        String base = SocietyRoles.BASE_ROLE;
        return SocietyRoles.EVERYDAY.stream().flatMap(role -> Stream.of(role, role + "," + base, base + "," + role)).toList();
    }

    private Map<Long, List<String>> ownPermissions(Collection<Long> personIds) {
        return personIds.isEmpty() ? Map.of() : permissionRows.findByUserIdIn(personIds).stream()
                .collect(Collectors.groupingBy(row -> row.getUser().getId(),
                        Collectors.mapping(RolePermission::getPermissionKey, Collectors.toList())));
    }

    // ── What is shown ────────────────────────────────────────────────────

    private AccessReviewOverview overviewOf(Long communityId) {
        List<AccessReview> latest = reviews.findLatest(communityId);
        Map<Long, List<AccessReviewItem>> held = latest.isEmpty() ? Map.of()
                : items.findByReviewIdIn(latest.stream().map(AccessReview::getId).toList()).stream()
                .collect(Collectors.groupingBy(AccessReviewItem::getReviewId));
        Map<Long, AppUser> named = byId(latest.stream().flatMap(r -> Stream.of(r.getStartedBy(), r.getFinishedBy())));
        AccessReviewOverview.Summary current = null;
        List<AccessReviewOverview.Summary> past = new ArrayList<>();
        for (AccessReview review : latest) {
            if (review.isOpen()) {
                Set<Long> open = stillOpen(review).stream().map(AccessReviewItem::getId).collect(Collectors.toSet());
                Set<Long> gone = undecided(review).stream().map(AccessReviewItem::getId).filter(id -> !open.contains(id))
                        .collect(Collectors.toSet());
                current = summary(review, held.getOrDefault(review.getId(), List.of()), gone, named);
            } else if (past.size() < 10) {
                past.add(summary(review, held.getOrDefault(review.getId(), List.of()), Set.of(), named));
            }
        }
        AccessReviewSchedule schedule = schedules.findById(communityId).orElse(null);
        return new AccessReviewOverview(current, past, schedule == null ? null : schedule.getEveryMonths(),
                schedule == null ? null : schedule.getNextOn());
    }

    /** @param gone undecided items that are no longer held */
    private static AccessReviewOverview.Summary summary(AccessReview review, List<AccessReviewItem> all, Set<Long> gone,
                                                        Map<Long, AppUser> named) {
        Map<Decision, Long> counts = all.stream().filter(item -> item.getDecision() != null)
                .collect(Collectors.groupingBy(AccessReviewItem::getDecision, Collectors.counting()));
        long open = all.stream().filter(item -> item.getDecision() == null && !gone.contains(item.getId())).count();
        return new AccessReviewOverview.Summary(review.getId(), review.getStartedAt(), nameOf(review.getStartedBy(), named),
                review.getDueOn(), review.getFinishedAt(), nameOf(review.getFinishedBy(), named),
                counts.getOrDefault(Decision.KEEP, 0L).intValue(), counts.getOrDefault(Decision.REMOVE, 0L).intValue(), (int) open);
    }

    private static AccessReviewItemResponse view(AccessReviewItem item, Long communityId, AppUser admin, Map<Long, AppUser> named,
                                                 Map<Long, List<String>> own) {
        AppUser person = named.get(item.getPersonId());
        boolean held = holds(person, item, communityId, own);
        List<String> personal = own.getOrDefault(item.getPersonId(), List.of());
        return new AccessReviewItemResponse(item.getId(), item.getPersonId(), person == null ? null : person.getFullName(),
                person == null ? null : Stream.of(person.getBlock(), person.getFlatNo())
                        .filter(part -> part != null && !part.isBlank()).collect(Collectors.joining("-")),
                item.getRoleName(), item.getRoleName() == null && held ? personal.stream().sorted().toList() : List.of(),
                person == null || !communityId.equals(rolesHeldIn(person)) ? List.of()
                        : reviewedRolesOf(person).stream().filter(role -> !role.equals(item.getRoleName())).toList(),
                person != null && !Boolean.TRUE.equals(person.getIsActive()), held, item.getPersonId().equals(admin.getId()),
                item.getRoleName() != null && held && !personal.isEmpty(), item.getDecision(),
                nameOf(item.getDecidedBy(), named), item.getDecidedAt());
    }

    private static String nameOf(Long id, Map<Long, AppUser> named) {
        return id == null ? null : SocietyRoles.nameOf(named.get(id));
    }

    private Map<Long, AppUser> byId(Stream<Long> ids) {
        Set<Long> wanted = ids.filter(Objects::nonNull).collect(Collectors.toSet());
        return wanted.isEmpty() ? Map.of()
                : people.findAllById(wanted).stream().collect(Collectors.toMap(AppUser::getId, Function.identity()));
    }
}
