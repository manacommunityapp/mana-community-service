package com.manacommunity.api.visitor.service;

import com.manacommunity.api.visitor.dto.CreateGroupInviteRequest;
import com.manacommunity.api.visitor.entity.GroupGuest;
import com.manacommunity.api.visitor.entity.GroupInvite;
import com.manacommunity.api.visitor.repository.GroupInviteRepository;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import com.manacommunity.api.visitor.dto.GroupEntryView;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class GroupInviteService {

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private GatePhotoStore gatePhotos;

    private final GroupInviteRepository repo;
    private final com.manacommunity.api.service.NotificationManagementService notifications;

    public List<GroupInvite> getMyInvites(AppUser user) {
        return repo.findByHostIdOrderByCreatedAtDesc(user.getId());
    }

    public GroupInvite create(CreateGroupInviteRequest req, AppUser user) {
        GroupInvite invite = GroupInvite.builder()
                .host(user).community(user.getCommunity())
                .title(req.getTitle())
                .eventDate(req.getEventDate() != null ? LocalDate.parse(req.getEventDate()) : null)
                .passCode(UUID.randomUUID().toString().substring(0, 8).toUpperCase())
                .status("ACTIVE").build();
        if (req.getGuests() != null) {
            req.getGuests().forEach(g -> invite.getGuests().add(GroupGuest.builder()
                    .groupInvite(invite).name(g.getName())
                    .phone(g.getPhone()).vehicleNumber(g.getVehicleNumber()).build()));
        }
        return repo.save(invite);
    }

    @Transactional
    public void cancel(Long id, AppUser user) {
        GroupInvite invite = repo.findById(id).orElseThrow(() -> new RuntimeException("Not found"));
        if (!invite.getHost().getId().equals(user.getId())) throw new RuntimeException("Not authorized");
        invite.setStatus("CANCELLED");
        repo.save(invite);
    }

    @Transactional
    public GroupInvite addGuest(Long id, CreateGroupInviteRequest.GuestDto g, AppUser user) {
        GroupInvite invite = repo.findById(id).orElseThrow(() -> new RuntimeException("Not found"));
        if (!invite.getHost().getId().equals(user.getId())) throw new RuntimeException("Not authorized");
        invite.getGuests().add(GroupGuest.builder()
                .groupInvite(invite).name(g.getName())
                .phone(g.getPhone()).vehicleNumber(g.getVehicleNumber()).build());
        GroupInvite saved = repo.save(invite);
        // The guest list is part of the answer, which is written after this transaction ends.
        org.hibernate.Hibernate.initialize(saved.getGuests());
        return saved;
    }

    /** Guard looks up a group by the code the host shared. Only inside the guard's own community. */
    @Transactional(readOnly = true)
    public GroupEntryView lookupForGate(String code, Long gateCommunityId) {
        GroupInvite invite = repo.findByPassCode(code == null ? "" : code.trim().toUpperCase())
                .orElseThrow(() -> new IllegalArgumentException("No group invite with that code"));
        assertGateAccess(invite, gateCommunityId);
        return view(invite);
    }

    /**
     * Admits one guest of a group. Only the invite's own community can do it, only while the
     * invite is active and only on the event day; a guest cannot be admitted twice.
     */
    @Transactional
    public GroupEntryView checkInGuest(Long inviteId, Long guestId, String guardName, String photo,
                                       Long gateCommunityId) {
        return checkInGuest(inviteId, guestId, guardName, photo, gateCommunityId, null);
    }

    @Transactional
    public GroupEntryView checkInGuest(Long inviteId, Long guestId, String guardName, String photo,
                                       Long gateCommunityId, Long guardUserId) {
        GroupInvite invite = repo.findById(inviteId)
                .orElseThrow(() -> new IllegalArgumentException("Group invite not found: " + inviteId));
        assertGateAccess(invite, gateCommunityId);
        if (!"ACTIVE".equals(invite.getStatus())) {
            throw new IllegalStateException("This group invite is " + invite.getStatus());
        }
        if (invite.getEventDate() != null && !invite.getEventDate().equals(LocalDate.now())) {
            throw new IllegalStateException("This group invite is for " + invite.getEventDate());
        }
        GroupGuest guest = invite.getGuests().stream()
                .filter(g -> g.getId().equals(guestId)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Guest not part of this invite"));
        if (Boolean.TRUE.equals(guest.getIsCheckedIn())) {
            throw new IllegalStateException(guest.getName() + " is already checked in");
        }
        guest.setIsCheckedIn(true);
        guest.setCheckedInAt(LocalDateTime.now());
        guest.setCheckedInBy(guardName);
        if (photo != null && !photo.isBlank()) {
            guest.setEntryPhoto(gatePhotos != null ? gatePhotos.keep(photo, guardUserId) : photo);
        }
        repo.save(invite);
        tellHost(invite, guest);
        return view(invite);
    }

    /** The host hears that a guest has arrived; a failed notice never blocks the guard. */
    private void tellHost(GroupInvite invite, GroupGuest guest) {
        if (invite.getHost() == null || notifications == null) return;
        try {
            long arrived = invite.getGuests().stream().filter(g -> Boolean.TRUE.equals(g.getIsCheckedIn())).count();
            notifications.createNotification(
                    invite.getHost().getId(),
                    com.manacommunity.api.model.NotificationType.VISITOR_CHECK_IN,
                    com.manacommunity.api.model.NotificationCategory.COMMUNITY,
                    "Guest arrived",
                    guest.getName() + " has arrived for " + invite.getTitle() + " (" + arrived + " of " + invite.getGuests().size() + ").",
                    "/visitors",
                    com.manacommunity.api.model.ReferenceType.VISITOR_PASS,
                    invite.getId(),
                    com.manacommunity.api.model.NotificationPriority.NORMAL,
                    null,
                    invite.getCommunity() != null ? invite.getCommunity().getId() : null);
        } catch (RuntimeException e) {
            // the guard has already let the guest in; the host's notice is best effort
        }
    }

    private void assertGateAccess(GroupInvite invite, Long gateCommunityId) {
        Long inviteCommunity = invite.getCommunity() != null ? invite.getCommunity().getId() : null;
        if (gateCommunityId == null || inviteCommunity == null || !inviteCommunity.equals(gateCommunityId)) {
            throw new AccessDeniedException("Group invite belongs to another community");
        }
    }

    private GroupEntryView view(GroupInvite invite) {
        List<GroupEntryView.Guest> guests = invite.getGuests().stream().map(g -> GroupEntryView.Guest.builder()
                .id(g.getId()).name(g.getName()).vehicleNumber(g.getVehicleNumber())
                .checkedIn(Boolean.TRUE.equals(g.getIsCheckedIn()))
                .checkedInAt(g.getCheckedInAt() != null ? g.getCheckedInAt().toString() : null)
                .hasEntryPhoto(g.hasEntryPhoto()).build()).toList();
        AppUser host = invite.getHost();
        return GroupEntryView.builder()
                .inviteId(invite.getId()).title(invite.getTitle())
                .eventDate(invite.getEventDate() != null ? invite.getEventDate().toString() : null)
                .status(invite.getStatus())
                .hostName(host != null ? host.getFullName() : null)
                .flatNumber(host != null ? host.getFlatNo() : null)
                .totalGuests(guests.size())
                .checkedInCount((int) guests.stream().filter(GroupEntryView.Guest::isCheckedIn).count())
                .guests(guests).build();
    }
}
