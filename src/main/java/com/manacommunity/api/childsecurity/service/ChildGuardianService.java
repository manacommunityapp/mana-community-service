package com.manacommunity.api.childsecurity.service;

import com.manacommunity.api.childsecurity.entity.ChildExitRequest;
import com.manacommunity.api.childsecurity.entity.ChildProfile;
import com.manacommunity.api.childsecurity.entity.GuardianAuthorization;
import com.manacommunity.api.childsecurity.entity.GuardianAuthorization.AuthorizationLevel;
import com.manacommunity.api.childsecurity.entity.GuardianAuthorization.GuardianRole;
import com.manacommunity.api.childsecurity.repository.ChildExitRequestRepository;
import com.manacommunity.api.childsecurity.repository.ChildProfileRepository;
import com.manacommunity.api.childsecurity.repository.GuardianAuthorizationRepository;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.safety.alert.SafetyAlertDispatcher;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The parent's side of child exit security: registering a child and further guardians, and seeing
 * the requests waiting at the gate. A parent's registration takes effect once the society office
 * verifies it, so nobody can claim a child by registration alone.
 */
@Service
@RequiredArgsConstructor
public class ChildGuardianService {

    private static final int MAX_GUARDIANS = 6;
    private static final int RECENT_ANSWERED = 10;

    private final ChildProfileRepository children;
    private final GuardianAuthorizationRepository guardians;
    private final ChildExitRequestRepository exits;
    private final SafetyAlertDispatcher dispatcher;

    public record NewChild(String childName, Integer age, String schoolName, Boolean exitLockEnabled) {
    }

    public record NewGuardian(String name, String phone, String relationship, String kind) {
    }

    public record GuardianView(Long id, String name, String relationship, String role) {
    }

    public record ChildView(Long id, String childName, String flatNumber, String schoolName, boolean exitLockEnabled,
                            String status, boolean primary, List<GuardianView> guardians) {
    }

    public record ExitView(Long requestId, Long guardianId, String childName, String flatNumber, String towerName,
                           String gateId, String guardOnDuty, String exitType, String status, String companionName,
                           String companionRelation, String companionPhone, LocalDateTime requestedAt,
                           boolean canApprove, String approvedByName) {
    }

    @Transactional(readOnly = true)
    public List<ChildView> myChildren(String communityId, AppUser parent) {
        Map<Long, GuardianAuthorization> mine = entriesFor(communityId, parent);
        return mine.entrySet().stream()
                .flatMap(e -> children.findByIdAndCommunityId(e.getKey(), communityId).stream()
                        .map(child -> view(child, e.getValue())))
                .toList();
    }

    /** Pending requests first, then the latest answered ones. */
    @Transactional(readOnly = true)
    public List<ExitView> myExits(String communityId, AppUser parent) {
        Map<Long, GuardianAuthorization> mine = entriesFor(communityId, parent);
        if (mine.isEmpty()) {
            return List.of();
        }
        List<ExitView> pending = new ArrayList<>();
        List<ExitView> answered = new ArrayList<>();
        for (ChildExitRequest request : exits.findByCommunityIdAndChildIdInOrderByRequestedAtDesc(communityId, mine.keySet())) {
            GuardianAuthorization me = mine.get(request.getChildId());
            boolean open = request.getStatus() == ChildExitRequest.ExitRequestStatus.PENDING;
            ExitView view = new ExitView(request.getId(), me.getId(), request.getChildName(), request.getFlatNumber(),
                    request.getTowerName(), request.getGateId(), request.getGuardOnDuty(),
                    request.getExitType().name(), request.getStatus().name(), request.getCompanionName(),
                    request.getCompanionRelation(), request.getCompanionPhone(), request.getRequestedAt(),
                    open && mayApprove(me, request.getChildId()), request.getApprovedByName());
            if (open) {
                pending.add(view);
            } else if (answered.size() < RECENT_ANSWERED) {
                answered.add(view);
            }
        }
        pending.addAll(answered);
        return pending;
    }

    @Transactional
    public ChildView register(String communityId, AppUser parent, NewChild child) {
        if (child.childName() == null || child.childName().isBlank()) {
            throw new InvalidInputException("The child's name is required.");
        }
        if (parent.getFlatNo() == null || parent.getFlatNo().isBlank()) {
            throw new InvalidInputException("Add your flat number to your profile first.");
        }
        ChildProfile saved = children.save(ChildProfile.builder()
                .communityId(communityId)
                .childName(child.childName().trim())
                .age(child.age() == null ? 0 : child.age())
                .schoolName(child.schoolName())
                .flatNumber(parent.getFlatNo())
                .towerName(parent.getTower() != null ? parent.getTower() : parent.getBlock())
                .exitLockEnabled(child.exitLockEnabled() == null || child.exitLockEnabled())
                .status(ChildProfile.ChildStatus.INACTIVE)
                .build());
        GuardianAuthorization me = guardians.save(GuardianAuthorization.builder()
                .childId(saved.getId()).communityId(communityId).userId(parent.getId())
                .guardianName(parent.getFullName()).guardianPhone(parent.getPhone()).guardianEmail(parent.getEmail())
                .relationship("Parent").role(GuardianRole.PRIMARY_PARENT).authLevel(AuthorizationLevel.FULL_APPROVE)
                .escalationOrder(1).ivrEnabled(true).pushNotificationEnabled(true).isActive(true)
                .build());
        return view(saved, me);
    }

    /** Only a primary parent decides who else is asked. {@code kind}: PARENT, EMERGENCY or PICKUP. */
    @Transactional
    public ChildView addGuardian(String communityId, AppUser parent, Long childId, NewGuardian request) {
        GuardianAuthorization me = entriesFor(communityId, parent).get(childId);
        if (me == null || me.getRole() != GuardianRole.PRIMARY_PARENT) {
            throw new UnauthorizedActionException("Only the child's primary parent can add guardians");
        }
        ChildProfile child = children.findByIdAndCommunityId(childId, communityId)
                .orElseThrow(() -> new ResourceNotFoundException("Child", childId));
        if (request.name() == null || request.name().isBlank()
                || GuardianIdentity.lastTenDigits(request.phone()).length() != 10) {
            throw new InvalidInputException("A name and a 10-digit phone number are required.");
        }
        List<GuardianAuthorization> existing = guardians.findByChildIdAndIsActiveTrue(childId);
        if (existing.size() >= MAX_GUARDIANS) {
            throw new InvalidInputException("A child can have at most " + MAX_GUARDIANS + " guardians.");
        }
        String kind = request.kind() == null ? "PARENT" : request.kind().toUpperCase();
        GuardianRole role = switch (kind) {
            case "PARENT" -> GuardianRole.SECONDARY_PARENT;
            case "EMERGENCY" -> GuardianRole.EMERGENCY_CONTACT;
            case "PICKUP" -> GuardianRole.AUTHORIZED_PICKUP;
            default -> throw new InvalidInputException("Unknown guardian kind: " + request.kind());
        };
        Long memberId = dispatcher.findUserByPhone(request.phone())
                .filter(u -> u.getCommunity() != null && communityId.equals(String.valueOf(u.getCommunity().getId())))
                .map(AppUser::getId)
                .orElse(null);
        guardians.save(GuardianAuthorization.builder()
                .childId(childId).communityId(communityId).userId(memberId)
                .guardianName(request.name().trim()).guardianPhone(request.phone().trim())
                .relationship(request.relationship()).role(role)
                .authLevel(role == GuardianRole.AUTHORIZED_PICKUP ? AuthorizationLevel.VIEW_ONLY
                        : role == GuardianRole.EMERGENCY_CONTACT ? AuthorizationLevel.EMERGENCY_ONLY
                        : AuthorizationLevel.FULL_APPROVE)
                .escalationOrder(existing.size() + 1).ivrEnabled(true)
                .pushNotificationEnabled(memberId != null).isActive(true)
                .build());
        return view(child, me);
    }

    /** The society office confirms the child and the parent before the gate can use the record. */
    @Transactional
    public ChildProfile verify(String communityId, Long childId) {
        ChildProfile child = children.findByIdAndCommunityId(childId, communityId)
                .orElseThrow(() -> new ResourceNotFoundException("Child", childId));
        child.setStatus(ChildProfile.ChildStatus.ACTIVE);
        return children.save(child);
    }

    /** The caller's own entry per child. */
    private Map<Long, GuardianAuthorization> entriesFor(String communityId, AppUser user) {
        return guardians.findByCommunityIdAndIsActiveTrue(communityId).stream()
                .filter(g -> GuardianIdentity.matches(g, user))
                .collect(Collectors.toMap(GuardianAuthorization::getChildId, Function.identity(), (first, other) -> first));
    }

    /** Mirrors the rules applied when the answer arrives. */
    private boolean mayApprove(GuardianAuthorization me, Long childId) {
        if (me.getAuthLevel() == AuthorizationLevel.VIEW_ONLY) {
            return false;
        }
        boolean primaryOnly = children.findById(childId).map(ChildProfile::isExitLockEnabled).orElse(false);
        return !primaryOnly || me.getRole() == GuardianRole.PRIMARY_PARENT;
    }

    private ChildView view(ChildProfile child, GuardianAuthorization me) {
        return new ChildView(child.getId(), child.getChildName(), child.getFlatNumber(), child.getSchoolName(),
                child.isExitLockEnabled(), child.getStatus() == null ? "ACTIVE" : child.getStatus().name(),
                me.getRole() == GuardianRole.PRIMARY_PARENT,
                guardians.findByChildIdAndIsActiveTrue(child.getId()).stream()
                        .map(g -> new GuardianView(g.getId(), g.getGuardianName(), g.getRelationship(), g.getRole().name()))
                        .toList());
    }
}
