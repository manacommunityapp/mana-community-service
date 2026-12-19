package com.manacommunity.api.education.controller;

import com.manacommunity.api.education.service.EducationHostelTransportService;
import com.manacommunity.api.education.service.EducationLibraryService;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** Library reservations/fines, hostel roll call/mess menu and transport maintenance/fuel/route overview. */
@RestController
@RequestMapping("/api/education/institutions/{institutionId}")
@RequiredArgsConstructor
public class EducationCampusGapsController {
    private final EducationLibraryService library;
    private final EducationHostelTransportService campus;

    private static final String ISO = "yyyy-MM-dd";

    // ---- Library ----
    @GetMapping("/library/settings")
    public Map<String, Object> librarySettings(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId) {
        return library.settings(a, institutionId);
    }

    @PutMapping("/library/settings")
    public Map<String, Object> updateLibrarySettings(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @RequestBody Map<String, Object> body) {
        return library.updateSettings(a, institutionId, body);
    }

    @PostMapping("/library/books/{bookId}/reservations")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> reserve(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @PathVariable long bookId, @RequestBody Map<String, Object> body) {
        return library.reserve(a, institutionId, bookId, body);
    }

    @GetMapping("/library/reservations")
    public List<Map<String, Object>> reservations(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId,
                                                  @RequestParam(required = false) Long studentId, @RequestParam(required = false) String status) {
        return library.reservations(a, institutionId, studentId, status);
    }

    @PostMapping("/library/reservations/{reservationId}/cancel")
    public Map<String, Object> cancelReservation(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @PathVariable long reservationId) {
        return library.cancelReservation(a, institutionId, reservationId);
    }

    @GetMapping("/library/fines")
    public List<Map<String, Object>> fines(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId,
                                           @RequestParam(required = false) Long studentId, @RequestParam(required = false) String status) {
        return library.fines(a, institutionId, studentId, status);
    }

    @PostMapping("/library/fines/{fineId}/settle")
    public Map<String, Object> settleFine(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @PathVariable long fineId, @RequestBody Map<String, Object> body) {
        return library.settleFine(a, institutionId, fineId, body);
    }

    @GetMapping("/library/overdue")
    public List<Map<String, Object>> overdue(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId) {
        return library.overdue(a, institutionId);
    }

    // ---- Hostel ----
    @GetMapping("/hostel/roll-call")
    public List<Map<String, Object>> rollCallSheet(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId,
                                                   @RequestParam(required = false) @DateTimeFormat(pattern = ISO) LocalDate date, @RequestParam String session) {
        return campus.rollCallSheet(a, institutionId, date, session);
    }

    @PostMapping("/hostel/roll-call")
    public Map<String, Object> markRollCall(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @RequestBody Map<String, Object> body) {
        return campus.markRollCall(a, institutionId, body);
    }

    @GetMapping("/students/{studentId}/hostel/roll-calls")
    public List<Map<String, Object>> rollCallHistory(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @PathVariable long studentId,
                                                     @RequestParam(required = false) @DateTimeFormat(pattern = ISO) LocalDate from) {
        return campus.rollCallHistory(a, institutionId, studentId, from);
    }

    @PutMapping("/hostel/mess-menu")
    public Map<String, Object> setMessMenu(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @RequestBody Map<String, Object> body) {
        return campus.setMessMenu(a, institutionId, body);
    }

    @GetMapping("/hostel/mess-menu")
    public List<Map<String, Object>> messMenu(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId,
                                              @RequestParam(required = false) @DateTimeFormat(pattern = ISO) LocalDate from,
                                              @RequestParam(required = false) @DateTimeFormat(pattern = ISO) LocalDate to) {
        return campus.messMenu(a, institutionId, from, to);
    }

    // ---- Transport ----
    @GetMapping("/transport/vehicles")
    public List<Map<String, Object>> vehicles(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId) {
        return campus.vehicles(a, institutionId);
    }

    @PostMapping("/transport/vehicles/{vehicleId}/maintenance")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> addMaintenance(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @PathVariable long vehicleId, @RequestBody Map<String, Object> body) {
        return campus.addMaintenance(a, institutionId, vehicleId, body);
    }

    @GetMapping("/transport/maintenance")
    public List<Map<String, Object>> maintenance(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @RequestParam(required = false) Long vehicleId) {
        return campus.maintenance(a, institutionId, vehicleId);
    }

    @GetMapping("/transport/maintenance/due")
    public List<Map<String, Object>> maintenanceDue(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @RequestParam(defaultValue = "30") int withinDays) {
        return campus.maintenanceDue(a, institutionId, withinDays);
    }

    @PostMapping("/transport/vehicles/{vehicleId}/fuel")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> addFuel(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @PathVariable long vehicleId, @RequestBody Map<String, Object> body) {
        return campus.addFuel(a, institutionId, vehicleId, body);
    }

    @GetMapping("/transport/fuel")
    public List<Map<String, Object>> fuel(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @RequestParam(required = false) Long vehicleId) {
        return campus.fuelLogs(a, institutionId, vehicleId);
    }

    @GetMapping("/transport/fuel/summary")
    public List<Map<String, Object>> fuelSummary(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId,
                                                 @RequestParam(required = false) @DateTimeFormat(pattern = ISO) LocalDate from,
                                                 @RequestParam(required = false) @DateTimeFormat(pattern = ISO) LocalDate to) {
        return campus.fuelSummary(a, institutionId, from, to);
    }

    @GetMapping("/transport/route-overview")
    public List<Map<String, Object>> routeOverview(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId) {
        return campus.routeOverview(a, institutionId);
    }
}
