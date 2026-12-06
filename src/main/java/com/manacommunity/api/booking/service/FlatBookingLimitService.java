package com.manacommunity.api.booking.service;

import com.manacommunity.api.booking.entity.Resource;
import com.manacommunity.api.booking.entity.enums.BookingStatus;
import com.manacommunity.api.booking.repository.ResourceBookingRepository;
import com.manacommunity.api.resident.model.FlatMembership;
import com.manacommunity.api.resident.repository.FlatMembershipRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/** Applies a resource's per-flat limits across everyone who shares the booker's flat. */
@Service
@RequiredArgsConstructor
public class FlatBookingLimitService {

    private static final List<BookingStatus> UPCOMING = List.of(BookingStatus.PENDING, BookingStatus.CONFIRMED);
    private static final List<BookingStatus> VOID = List.of(BookingStatus.CANCELLED, BookingStatus.REJECTED);

    private final ResourceBookingRepository bookings;
    private final FlatMembershipRepository memberships;
    private final AppUserRepository users;

    /** Call with the resource row locked, so two members of a flat cannot both take the last booking. */
    public void requireRoom(Resource resource, AppUser booker, LocalDate date) {
        int active = limit(resource.getMaxActiveBookingsPerFlat());
        int monthly = limit(resource.getMaxBookingsPerFlatPerMonth());
        if ((active == 0 && monthly == 0) || booker == null || booker.getCommunity() == null) {
            return;
        }
        Set<Long> household = household(booker);
        if (active > 0 && bookings.countByResourceIdAndBookedByIdInAndStatusIn(resource.getId(), household, UPCOMING) >= active) {
            throw new IllegalStateException("Your flat already holds " + active + " upcoming booking(s) of "
                    + resource.getName() + ", the most allowed.");
        }
        if (monthly > 0) {
            YearMonth month = YearMonth.from(date);
            if (bookings.countByResourceIdAndBookedByIdInAndStatusNotInAndBookingDateBetween(
                    resource.getId(), household, VOID, month.atDay(1), month.atEndOfMonth()) >= monthly) {
                throw new IllegalStateException("Your flat has reached " + monthly + " booking(s) of "
                        + resource.getName() + " for " + month.getMonth() + " " + month.getYear() + ".");
            }
        }
    }

    Set<Long> household(AppUser booker) {
        Long communityId = booker.getCommunity().getId();
        Set<Long> ids = new LinkedHashSet<>();
        ids.add(booker.getId());
        List<FlatMembership> all = memberships.findByCommunityIdWithFlatAndUser(communityId).stream()
                .filter(m -> m.getFlat() != null && m.getUser() != null && !"REVOKED".equalsIgnoreCase(m.getAppAccessStatus()))
                .toList();
        Set<Long> flats = all.stream().filter(m -> booker.getId().equals(m.getUser().getId()))
                .map(m -> m.getFlat().getId()).collect(Collectors.toSet());
        all.stream().filter(m -> flats.contains(m.getFlat().getId())).forEach(m -> ids.add(m.getUser().getId()));
        // Accounts that only carry a flat number: same number in the same tower or block.
        if (booker.getFlatNo() != null && !booker.getFlatNo().isBlank()) {
            users.findByCommunityIdAndFlatNoQuery(communityId, booker.getFlatNo()).stream()
                    .filter(u -> Objects.equals(tower(u), tower(booker)))
                    .forEach(u -> ids.add(u.getId()));
        }
        return ids;
    }

    private static String tower(AppUser user) {
        String value = user.getTower() != null ? user.getTower() : user.getBlock();
        return value == null ? "" : value.trim().toUpperCase();
    }

    private static int limit(Integer value) {
        return value == null || value < 0 ? 0 : value;
    }
}
