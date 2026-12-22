package com.manacommunity.api.mobile.schoolbus;

import com.manacommunity.api.mobile.schoolbus.SchoolBusCrewService.*;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * School-bus driver and attendant actions, from Mana Field. Access is by the bus's driver or
 * attendant phone matching the signed-in account; anyone else gets "not found".
 */
@RestController
@RequestMapping({"/api/school-bus/crew", "/api/mobility/school-bus/crew"})
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class SchoolBusCrewController {

    private final SchoolBusCrewService service;
    private final LoggedInUserService loggedInUserService;

    public record CrewBusSummary(Long id, String busNumber, String routeName, String schoolName, String status) {}

    @GetMapping("/buses")
    public List<CrewBusSummary> myBuses(@AuthenticationPrincipal UserPrincipal principal) {
        return service.myBuses(loggedInUserService.resolve(principal)).stream()
                .map(b -> new CrewBusSummary(b.getId(), b.getBusNumber(), b.getRouteName(), b.getSchoolName(), b.getStatus()))
                .toList();
    }

    @GetMapping("/buses/{busId}")
    public CrewBusView bus(@PathVariable Long busId, @AuthenticationPrincipal UserPrincipal principal) {
        return service.bus(loggedInUserService.resolve(principal), busId);
    }

    @PostMapping("/buses/{busId}/trip/start")
    public CrewBusView start(@PathVariable Long busId, @RequestBody Map<String, String> body,
                             @AuthenticationPrincipal UserPrincipal principal) {
        return service.startTrip(loggedInUserService.resolve(principal), busId, body.get("direction"));
    }

    @PostMapping("/buses/{busId}/trip/end")
    public CrewBusView end(@PathVariable Long busId, @AuthenticationPrincipal UserPrincipal principal) {
        return service.endTrip(loggedInUserService.resolve(principal), busId);
    }

    @PostMapping("/buses/{busId}/location")
    public CrewBusView location(@PathVariable Long busId, @RequestBody LocationUpdate update,
                                @AuthenticationPrincipal UserPrincipal principal) {
        return service.updateLocation(loggedInUserService.resolve(principal), busId, update);
    }

    @PostMapping("/buses/{busId}/children/{childId}/{mark}")
    public CrewBusView mark(@PathVariable Long busId, @PathVariable Long childId, @PathVariable String mark,
                            @AuthenticationPrincipal UserPrincipal principal) {
        Mark m = switch (mark.toLowerCase(java.util.Locale.ROOT)) {
            case "board", "boarded" -> Mark.BOARDED;
            case "drop", "dropped" -> Mark.DROPPED;
            case "absent" -> Mark.ABSENT;
            default -> throw new IllegalArgumentException("Unknown action: " + mark);
        };
        return service.mark(loggedInUserService.resolve(principal), busId, childId, m);
    }
}
