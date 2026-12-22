package com.manacommunity.api.mobile.schoolbus;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.model.Community;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * The society office adds and edits its school buses. The driver's and attendant's phone numbers
 * are how Mana Field recognises the bus crew, and parents pick a bus when they register a child.
 */
@Service
@RequiredArgsConstructor
public class SchoolBusAdminService {

    private final SchoolBusRepository busRepo;
    private final RegisteredChildRepository childRepo;

    public record BusRequest(String busNumber, String schoolName, String routeName, String routeNumber,
                             Integer capacity, String driverName, String driverPhone,
                             String attendantName, String attendantPhone,
                             String morningPickupTime, String afternoonDropTime) {}

    public record AdminBusView(Long id, String busNumber, String schoolName, String routeName, String routeNumber,
                               Integer capacity, String driverName, String driverPhone, String attendantName,
                               String attendantPhone, String morningPickupTime, String afternoonDropTime,
                               String status, int children) {}

    @Transactional(readOnly = true)
    public List<AdminBusView> list(Long communityId) {
        return busRepo.findByCommunityIdOrderBySchoolName(communityId).stream().map(this::view).toList();
    }

    @Transactional
    public AdminBusView create(Community community, BusRequest req) {
        BusRequest r = validated(req);
        if (busRepo.existsByCommunityIdAndBusNumberIgnoreCase(community.getId(), r.busNumber())) {
            throw new IllegalStateException("A bus with number " + r.busNumber() + " already exists.");
        }
        SchoolBus bus = SchoolBus.builder().community(community).status("IDLE").build();
        apply(bus, r);
        return view(busRepo.save(bus));
    }

    @Transactional
    public AdminBusView update(Long communityId, Long busId, BusRequest req) {
        SchoolBus bus = owned(communityId, busId);
        BusRequest r = validated(req);
        if (!bus.getBusNumber().equalsIgnoreCase(r.busNumber())
                && busRepo.existsByCommunityIdAndBusNumberIgnoreCase(communityId, r.busNumber())) {
            throw new IllegalStateException("A bus with number " + r.busNumber() + " already exists.");
        }
        apply(bus, r);
        bus.setUpdatedAt(LocalDateTime.now());
        return view(busRepo.save(bus));
    }

    /** Only a bus no child is registered on can be removed, so no family loses their bus silently. */
    @Transactional
    public void delete(Long communityId, Long busId) {
        SchoolBus bus = owned(communityId, busId);
        if (!childRepo.findByBusIdAndActiveTrue(busId).isEmpty()) {
            throw new IllegalStateException("Children are registered on this bus. Move them to another bus first.");
        }
        busRepo.delete(bus);
    }

    private SchoolBus owned(Long communityId, Long busId) {
        return busRepo.findById(busId)
                .filter(b -> b.getCommunity() != null && communityId.equals(b.getCommunity().getId()))
                .orElseThrow(() -> new ResourceNotFoundException("SchoolBus", busId));
    }

    private static void apply(SchoolBus bus, BusRequest r) {
        bus.setBusNumber(r.busNumber());
        bus.setSchoolName(r.schoolName());
        bus.setRouteName(r.routeName() != null ? r.routeName() : "Main Route");
        bus.setRouteNumber(r.routeNumber());
        if (r.capacity() != null) bus.setCapacity(r.capacity());
        bus.setDriverName(r.driverName());
        bus.setDriverPhone(r.driverPhone());
        bus.setAttendantName(r.attendantName());
        bus.setAttendantPhone(r.attendantPhone());
        bus.setMorningPickupTime(r.morningPickupTime());
        bus.setAfternoonDropTime(r.afternoonDropTime());
    }

    static String trimmed(String s, int max, String label, boolean required) {
        String t = s == null ? null : s.trim();
        if (t == null || t.isEmpty()) {
            if (required) throw new IllegalArgumentException(label + " is required.");
            return null;
        }
        if (t.length() > max) throw new IllegalArgumentException(label + " is too long (at most " + max + " characters).");
        return t;
    }

    static String phone(String s, String label, boolean required) {
        String t = trimmed(s, 20, label, required);
        if (t == null) return null;
        if (SchoolBusCrewService.lastTenDigits(t) == null) {
            throw new IllegalArgumentException(label + " must be a mobile number with at least 10 digits.");
        }
        // Stored as digits only, so Mana Field finds the crew however the number was typed.
        return t.replaceAll("\\D", "");
    }

    static BusRequest validated(BusRequest r) {
        if (r == null) throw new IllegalArgumentException("Bus details are required.");
        String driverPhone = phone(r.driverPhone(), "Driver phone", true);
        String attendantPhone = phone(r.attendantPhone(), "Attendant phone", false);
        if (attendantPhone != null && SchoolBusCrewService.lastTenDigits(attendantPhone).equals(SchoolBusCrewService.lastTenDigits(driverPhone))) {
            throw new IllegalArgumentException("The attendant's phone must differ from the driver's.");
        }
        Integer capacity = r.capacity();
        if (capacity != null && (capacity < 1 || capacity > 120)) {
            throw new IllegalArgumentException("Capacity must be between 1 and 120.");
        }
        return new BusRequest(
                trimmed(r.busNumber(), 30, "Bus number", true),
                trimmed(r.schoolName(), 150, "School", true),
                trimmed(r.routeName(), 100, "Route name", false),
                trimmed(r.routeNumber(), 30, "Route number", false),
                capacity,
                trimmed(r.driverName(), 100, "Driver name", true),
                driverPhone,
                trimmed(r.attendantName(), 100, "Attendant name", false),
                attendantPhone,
                trimmed(r.morningPickupTime(), 20, "Morning pickup time", false),
                trimmed(r.afternoonDropTime(), 20, "Afternoon drop time", false));
    }

    private AdminBusView view(SchoolBus b) {
        return new AdminBusView(b.getId(), b.getBusNumber(), b.getSchoolName(), b.getRouteName(), b.getRouteNumber(),
                b.getCapacity(), b.getDriverName(), b.getDriverPhone(), b.getAttendantName(), b.getAttendantPhone(),
                b.getMorningPickupTime(), b.getAfternoonDropTime(), b.getStatus(),
                childRepo.findByBusIdAndActiveTrue(b.getId()).size());
    }
}
