package com.manacommunity.api.booking.service;

import com.manacommunity.api.booking.entity.BookingInvite;
import com.manacommunity.api.booking.entity.ResourceBooking;
import com.manacommunity.api.booking.entity.enums.BookingStatus;
import com.manacommunity.api.booking.repository.BookingInviteRepository;
import com.manacommunity.api.booking.repository.ResourceBookingRepository;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.notification.orchestrator.NotificationDtos.UnifiedNotificationRequest;
import com.manacommunity.api.notification.orchestrator.NotificationEnums.NotificationCategory;
import com.manacommunity.api.notification.orchestrator.NotificationEnums.NotificationPriority;
import com.manacommunity.api.notification.orchestrator.UnifiedNotificationService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** A resident invites neighbours to a booking; each accepts or declines, and the host sees who is coming. */
@Slf4j
@Service
@RequiredArgsConstructor
public class BookingInviteService {

    static final int MOST_INVITEES = 20;
    private static final List<BookingStatus> LIVE = List.of(BookingStatus.PENDING, BookingStatus.CONFIRMED);

    private final BookingInviteRepository invites;
    private final ResourceBookingRepository bookings;
    private final AppUserRepository users;
    private final UnifiedNotificationService notifications;

    public record InviteView(BookingInvite invite, String amenity, LocalDate bookingDate, String startTime, String endTime, String host) {
    }

    @Transactional
    public List<BookingInvite> invite(AppUser host, Long bookingId, List<Long> residentIds, LocalDate today) {
        ResourceBooking booking = bookings.findById(bookingId).orElseThrow(() -> new ResourceNotFoundException("Booking", bookingId));
        if (booking.getBookedBy() == null || !booking.getBookedBy().getId().equals(host.getId())) {
            throw new UnauthorizedActionException("Only the person who booked can invite others.");
        }
        if (!LIVE.contains(booking.getStatus()) || booking.getBookingDate().isBefore(today)) {
            throw new InvalidInputException("You can only invite people to a booking that is still to come.");
        }
        if (residentIds == null || residentIds.isEmpty()) {
            throw new InvalidInputException("Choose at least one neighbour to invite.");
        }
        long already = invites.findByBookingIdOrderByInvitedAtAsc(bookingId).size();
        Long communityId = host.getCommunity() == null ? null : host.getCommunity().getId();
        List<BookingInvite> made = new ArrayList<>();
        for (Long id : residentIds.stream().distinct().toList()) {
            if (id == null || id.equals(host.getId()) || invites.existsByBookingIdAndInviteeId(bookingId, id)) {
                continue;
            }
            if (already + made.size() >= MOST_INVITEES) {
                throw new InvalidInputException("You can invite up to " + MOST_INVITEES + " people to one booking.");
            }
            AppUser neighbour = users.findById(id)
                    .filter(u -> u.getCommunity() != null && u.getCommunity().getId().equals(communityId))
                    .filter(u -> !Boolean.FALSE.equals(u.getIsActive()))
                    .orElseThrow(() -> new ResourceNotFoundException("Resident", id));
            made.add(invites.save(BookingInvite.builder().bookingId(bookingId).communityId(communityId).inviterId(host.getId())
                    .inviteeId(neighbour.getId()).inviteeName(neighbour.getFullName()).status(BookingInvite.Status.INVITED)
                    .invitedAt(LocalDateTime.now()).build()));
            tell(neighbour.getId(), host.getFullName() + " invited you to " + booking.getResource().getName(),
                    "On " + booking.getBookingDate() + " at " + booking.getStartTime() + ". Open the app to accept or decline.");
        }
        return made;
    }

    @Transactional(readOnly = true)
    public List<BookingInvite> forBooking(AppUser user, Long bookingId) {
        ResourceBooking booking = bookings.findById(bookingId).orElseThrow(() -> new ResourceNotFoundException("Booking", bookingId));
        List<BookingInvite> all = invites.findByBookingIdOrderByInvitedAtAsc(bookingId);
        boolean host = booking.getBookedBy() != null && booking.getBookedBy().getId().equals(user.getId());
        boolean guest = all.stream().anyMatch(i -> i.getInviteeId().equals(user.getId()));
        if (!host && !guest) {
            throw new ResourceNotFoundException("Booking", bookingId);
        }
        return all;
    }

    @Transactional(readOnly = true)
    public List<InviteView> mine(AppUser user) {
        List<InviteView> out = new ArrayList<>();
        for (BookingInvite invite : invites.findByInviteeIdOrderByInvitedAtDesc(user.getId())) {
            bookings.findById(invite.getBookingId()).ifPresent(b -> out.add(new InviteView(invite, b.getResource().getName(),
                    b.getBookingDate(), String.valueOf(b.getStartTime()), String.valueOf(b.getEndTime()),
                    b.getBookedBy() == null ? null : b.getBookedBy().getFullName())));
        }
        return out;
    }

    @Transactional
    public BookingInvite respond(AppUser user, Long inviteId, boolean accept) {
        BookingInvite invite = invites.findById(inviteId).filter(i -> i.getInviteeId().equals(user.getId()))
                .orElseThrow(() -> new ResourceNotFoundException("BookingInvite", inviteId));
        if (invite.getStatus() != BookingInvite.Status.INVITED) {
            throw new InvalidInputException("You already answered this invitation.");
        }
        invite.setStatus(accept ? BookingInvite.Status.ACCEPTED : BookingInvite.Status.DECLINED);
        invite.setRespondedAt(LocalDateTime.now());
        BookingInvite saved = invites.save(invite);
        tell(invite.getInviterId(), user.getFullName() + (accept ? " accepted" : " declined") + " your invitation",
                "They " + (accept ? "will join" : "cannot join") + " your booking.");
        return saved;
    }

    private void tell(Long userId, String title, String body) {
        try {
            notifications.orchestrate(UnifiedNotificationRequest.builder().recipientUserId(userId)
                    .category(NotificationCategory.AMENITY_BOOKING).priority(NotificationPriority.NORMAL)
                    .title(title).body(body).build());
        } catch (RuntimeException e) {
            log.warn("Could not notify user {} about a booking invitation: {}", userId, e.getMessage());
        }
    }
}
