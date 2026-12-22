package com.manacommunity.api.mobile.schoolbus;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.service.ExpoPushService;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * The school-bus driver's and attendant's side, used from Mana Field. A crew member is the account
 * whose mobile number matches the bus's driver or attendant phone. They run a trip (to school or
 * home), share the bus location, and mark each child boarded, dropped or absent; the parent's
 * school-bus screen shows the same trip log, and the parent gets a push for each step.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class SchoolBusCrewService {

    public static final String TO_SCHOOL = "TO_SCHOOL";
    public static final String FROM_SCHOOL = "FROM_SCHOOL";
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final DateTimeFormatter HHMM = DateTimeFormatter.ofPattern("hh:mm a", Locale.ENGLISH);

    private final SchoolBusRepository busRepo;
    private final RegisteredChildRepository childRepo;
    private final BusTripLogRepository tripRepo;
    private final ExpoPushService push;

    // ── Who the crew is ──────────────────────────────────────────────────

    static String lastTenDigits(String phone) {
        if (phone == null) return null;
        String d = phone.replaceAll("\\D", "");
        return d.length() >= 10 ? d.substring(d.length() - 10) : null;
    }

    public static boolean isCrew(SchoolBus bus, AppUser user) {
        String mine = lastTenDigits(user.getPhone());
        return mine != null && (mine.equals(lastTenDigits(bus.getDriverPhone())) || mine.equals(lastTenDigits(bus.getAttendantPhone())));
    }

    @Transactional(readOnly = true)
    public List<SchoolBus> myBuses(AppUser user) {
        String digits = lastTenDigits(user.getPhone());
        if (digits == null) return List.of();
        return busRepo.findByCrewPhoneEnding(digits).stream().filter(b -> isCrew(b, user)).toList();
    }

    SchoolBus crewBus(AppUser user, Long busId) {
        return busRepo.findById(busId).filter(b -> isCrew(b, user))
                .orElseThrow(() -> new ResourceNotFoundException("SchoolBus", busId));
    }

    // ── Trips ────────────────────────────────────────────────────────────

    static String activeDirection(SchoolBus bus) {
        String s = bus.getStatus() == null ? "" : bus.getStatus().toUpperCase(Locale.ROOT);
        return switch (s) {
            case "EN_ROUTE_SCHOOL" -> TO_SCHOOL;
            case "EN_ROUTE_HOME" -> FROM_SCHOOL;
            default -> null;
        };
    }

    private static String now() {
        return LocalTime.now(IST).format(HHMM);
    }

    private static LocalDate today() {
        return LocalDate.now(IST);
    }

    /** Start today's trip. Every child on the bus gets a trip log so the parent sees it at once. */
    @Transactional
    public CrewBusView startTrip(AppUser user, Long busId, String direction) {
        SchoolBus bus = crewBus(user, busId);
        String dir = TO_SCHOOL.equalsIgnoreCase(direction) ? TO_SCHOOL
                : FROM_SCHOOL.equalsIgnoreCase(direction) ? FROM_SCHOOL : null;
        if (dir == null) throw new IllegalArgumentException("Choose a trip to school or home.");
        String running = activeDirection(bus);
        if (running != null && !running.equals(dir)) {
            throw new IllegalStateException("Finish the current trip before starting another.");
        }
        bus.setStatus(TO_SCHOOL.equals(dir) ? "EN_ROUTE_SCHOOL" : "EN_ROUTE_HOME");
        bus.setProgressPercent(0);
        bus.setUpdatedAt(LocalDateTime.now());
        busRepo.save(bus);

        String startedAt = now();
        Set<Long> logged = new HashSet<>();
        tripRepo.findByBusIdAndTripDateAndDirection(busId, today(), dir).forEach(t -> logged.add(t.getChild().getId()));
        for (RegisteredChild child : childRepo.findByBusIdAndActiveTrue(busId)) {
            if (logged.contains(child.getId())) continue;
            child.setBoardingStatus("EXPECTED");
            childRepo.save(child);
            tripRepo.save(BusTripLog.builder().bus(bus).child(child).direction(dir).tripDate(today())
                    .departureTime(startedAt).build());
        }
        return view(bus);
    }

    @Transactional
    public CrewBusView endTrip(AppUser user, Long busId) {
        SchoolBus bus = crewBus(user, busId);
        String dir = activeDirection(bus);
        if (dir == null) throw new IllegalStateException("There is no trip running on this bus.");
        String endedAt = now();
        for (BusTripLog t : tripRepo.findByBusIdAndTripDateAndDirection(busId, today(), dir)) {
            if (t.getArrivalTime() == null) {
                t.setArrivalTime(endedAt);
                tripRepo.save(t);
            }
        }
        bus.setStatus(TO_SCHOOL.equals(dir) ? "AT_GATE" : "COMPLETED");
        bus.setProgressPercent(100);
        bus.setEtaMinutes(0);
        bus.setUpdatedAt(LocalDateTime.now());
        busRepo.save(bus);
        return view(bus);
    }

    /** The bus's live position, shown to parents on the tracking screen. */
    @Transactional
    public CrewBusView updateLocation(AppUser user, Long busId, LocationUpdate update) {
        SchoolBus bus = crewBus(user, busId);
        if (update == null || update.lat() == null || update.lng() == null
                || update.lat().abs().compareTo(BigDecimal.valueOf(90)) > 0
                || update.lng().abs().compareTo(BigDecimal.valueOf(180)) > 0) {
            throw new IllegalArgumentException("A valid location is required.");
        }
        bus.setCurrentLat(update.lat());
        bus.setCurrentLng(update.lng());
        bus.setLocationUpdatedAt(LocalDateTime.now());
        if (update.speedKmph() != null && update.speedKmph() >= 0) bus.setSpeedKmph(update.speedKmph());
        if (update.currentStop() != null) bus.setCurrentStop(update.currentStop());
        if (update.nextStop() != null) bus.setNextStop(update.nextStop());
        if (update.etaMinutes() != null && update.etaMinutes() >= 0) bus.setEtaMinutes(update.etaMinutes());
        bus.setUpdatedAt(LocalDateTime.now());
        busRepo.save(bus);
        return view(bus);
    }

    // ── Children ─────────────────────────────────────────────────────────

    public enum Mark { BOARDED, DROPPED, ABSENT }

    /** Mark a child on the running trip, and tell their parent. */
    @Transactional
    public CrewBusView mark(AppUser user, Long busId, Long childId, Mark mark) {
        SchoolBus bus = crewBus(user, busId);
        String dir = activeDirection(bus);
        if (dir == null) throw new IllegalStateException("Start the trip first.");
        RegisteredChild child = childRepo.findById(childId)
                .filter(c -> c.isActive() && c.getBus() != null && busId.equals(c.getBus().getId()))
                .orElseThrow(() -> new ResourceNotFoundException("RegisteredChild", childId));
        BusTripLog trip = tripRepo.findFirstByBusIdAndChildIdAndTripDateAndDirectionOrderByCreatedAtDesc(busId, childId, today(), dir)
                .orElseGet(() -> BusTripLog.builder().bus(bus).child(child).direction(dir).tripDate(today()).build());
        String at = now();
        String title;
        String body;
        switch (mark) {
            case BOARDED -> {
                if ("ABSENT".equals(child.getBoardingStatus()) || trip.getDroppedOffAt() != null) {
                    // Correcting an earlier mark: boarding again clears the absence.
                    trip.setNotes(null);
                    trip.setDroppedOffAt(null);
                }
                trip.setChildPickedUp(true);
                trip.setPickedUpAt(at);
                child.setBoardingStatus("ON_BOARD");
                title = child.getName() + " is on the bus";
                body = "Boarded bus " + bus.getBusNumber() + " at " + at + (TO_SCHOOL.equals(dir) ? " on the way to school." : " on the way home.");
            }
            case DROPPED -> {
                if (!trip.isChildPickedUp()) throw new IllegalStateException("Mark the child as boarded first.");
                trip.setDroppedOffAt(at);
                child.setBoardingStatus("DROPPED");
                title = TO_SCHOOL.equals(dir) ? child.getName() + " reached school" : child.getName() + " was dropped off";
                body = (TO_SCHOOL.equals(dir) ? "Dropped at " + bus.getSchoolName() : "Dropped at " + Optional.ofNullable(child.getStopName()).orElse("their stop")) + " at " + at + ".";
            }
            default -> {
                if (trip.isChildPickedUp() && trip.getDroppedOffAt() == null) {
                    throw new IllegalStateException("This child is on the bus. Mark them dropped instead.");
                }
                trip.setChildPickedUp(false);
                trip.setPickedUpAt(null);
                trip.setNotes("ABSENT");
                child.setBoardingStatus("ABSENT");
                title = child.getName() + " did not board";
                body = "Bus " + bus.getBusNumber() + " marked " + child.getName() + " absent at " + at + ".";
            }
        }
        child.setLastScanTimestamp(LocalDateTime.now().toString());
        childRepo.save(child);
        tripRepo.save(trip);
        notifyParent(child, title, body);
        return view(bus);
    }

    private void notifyParent(RegisteredChild child, String title, String body) {
        if (child.getUser() == null) return;
        try {
            push.sendToUser(child.getUser().getId(), title, body,
                    Map.of("route", "/school-bus", "childId", child.getId()), "default");
        } catch (RuntimeException e) {
            // A failed push must not undo the trip record the parent can still see in the app.
            log.warn("School bus push failed for child {}: {}", child.getId(), e.getMessage());
        }
    }

    // ── What the crew sees ───────────────────────────────────────────────

    @Transactional(readOnly = true)
    public CrewBusView bus(AppUser user, Long busId) {
        return view(crewBus(user, busId));
    }

    CrewBusView view(SchoolBus bus) {
        String dir = activeDirection(bus);
        Map<Long, BusTripLog> trips = new HashMap<>();
        if (dir != null) {
            tripRepo.findByBusIdAndTripDateAndDirection(bus.getId(), today(), dir).forEach(t -> trips.put(t.getChild().getId(), t));
        }
        List<CrewChild> children = childRepo.findByBusIdAndActiveTrue(bus.getId()).stream()
                .map(c -> {
                    BusTripLog t = trips.get(c.getId());
                    AppUser parent = c.getUser();
                    return new CrewChild(c.getId(), c.getName(), c.getGrade(), c.getStopName(), c.getPhotoUrl(),
                            dir == null ? null : Optional.ofNullable(c.getBoardingStatus()).orElse("EXPECTED"),
                            t != null ? t.getPickedUpAt() : null, t != null ? t.getDroppedOffAt() : null,
                            parent != null ? parent.getFullName() : null, parent != null ? parent.getPhone() : null);
                })
                .sorted(Comparator.comparing(CrewChild::stopName, Comparator.nullsLast(String::compareToIgnoreCase))
                        .thenComparing(CrewChild::name, Comparator.nullsLast(String::compareToIgnoreCase)))
                .toList();
        return new CrewBusView(bus.getId(), bus.getBusNumber(), bus.getRouteName(), bus.getSchoolName(),
                bus.getStatus(), dir, bus.getMorningPickupTime(), bus.getAfternoonDropTime(),
                bus.getCurrentLat(), bus.getCurrentLng(), bus.getLocationUpdatedAt(), children);
    }

    public record LocationUpdate(BigDecimal lat, BigDecimal lng, Integer speedKmph, String currentStop,
                                 String nextStop, Integer etaMinutes) {}

    public record CrewChild(Long id, String name, String grade, String stopName, String photoUrl, String status,
                            String pickedUpAt, String droppedOffAt, String parentName, String parentPhone) {}

    public record CrewBusView(Long id, String busNumber, String routeName, String schoolName, String status,
                              String tripDirection, String morningPickupTime, String afternoonDropTime,
                              BigDecimal lat, BigDecimal lng, LocalDateTime locationUpdatedAt,
                              List<CrewChild> children) {}
}
