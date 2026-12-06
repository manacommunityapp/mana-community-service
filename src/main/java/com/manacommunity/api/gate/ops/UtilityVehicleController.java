package com.manacommunity.api.gate.ops;

import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/gate/utility-vehicles")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class UtilityVehicleController {

    private final UtilityVehicleService service;
    private final LoggedInUserService loggedInUserService;

    @PostMapping
    public ResponseEntity<UtilityVehicleEntry> enter(@RequestBody UtilityVehicleService.EntryRequest request,
                                                     @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(service.logEntry(loggedInUserService.resolve(principal), request, LocalDateTime.now()));
    }

    @PutMapping("/{id}/exit")
    public UtilityVehicleEntry exit(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal principal) {
        return service.logExit(loggedInUserService.resolve(principal), id, LocalDateTime.now());
    }

    @GetMapping("/inside")
    public List<UtilityVehicleEntry> inside(@AuthenticationPrincipal UserPrincipal principal) {
        return service.inside(loggedInUserService.resolve(principal));
    }

    /** The log for a date range (today by default), with visits and quantity by vehicle type. */
    @GetMapping
    public Map<String, Object> log(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                   @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                   @AuthenticationPrincipal UserPrincipal principal) {
        AppUser staff = loggedInUserService.resolve(principal);
        List<UtilityVehicleEntry> rows = service.between(staff, from, to);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("entries", rows);
        body.put("totals", UtilityVehicleService.totals(rows));
        return body;
    }
}
