package com.manacommunity.api.gate.ops;

import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/gate/material-passes")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class MaterialGatePassController {

    private final MaterialGatePassService service;
    private final LoggedInUserService loggedInUserService;

    public record DecisionRequest(boolean approved, String note) {
    }

    public record ClearRequest(String passCode, String gate, String note) {
    }

    @GetMapping
    public List<Map<String, Object>> list(@AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return service.list(user).stream().map(p -> view(p, user)).toList();
    }

    @PostMapping
    public ResponseEntity<Map<String, Object>> request(@RequestBody MaterialGatePassService.Request request,
                                                       @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.status(HttpStatus.CREATED).body(view(service.request(user, request, LocalDate.now()), user));
    }

    @PutMapping("/{id}/decision")
    public Map<String, Object> decide(@PathVariable Long id, @RequestBody DecisionRequest request,
                                      @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return view(service.decide(user, id, request.approved(), request.note()), user);
    }

    @PutMapping("/{id}/cancel")
    public Map<String, Object> cancel(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return view(service.cancel(user, id), user);
    }

    @GetMapping("/lookup")
    public Map<String, Object> lookup(@RequestParam String code, @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return view(service.lookup(user, code), user);
    }

    @PostMapping("/clear")
    public Map<String, Object> clear(@RequestBody ClearRequest request, @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return view(service.clear(user, request.passCode(), request.gate(), request.note(), LocalDate.now()), user);
    }

    /** The code is shown to whoever asked for the pass; a guard is given it by the person at the gate. */
    private static Map<String, Object> view(MaterialGatePass p, AppUser viewer) {
        boolean owner = p.getRequestedBy().equals(viewer.getId());
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", p.getId());
        m.put("direction", p.getDirection());
        m.put("description", p.getDescription());
        m.put("items", p.getItems());
        m.put("vehicleNumber", p.getVehicleNumber());
        m.put("carrierName", p.getCarrierName());
        m.put("carrierPhone", p.getCarrierPhone());
        m.put("expectedDate", p.getExpectedDate());
        m.put("status", p.getStatus());
        m.put("passCode", owner ? p.getPassCode() : null);
        m.put("requestedByName", p.getRequestedByName());
        m.put("flatNumber", p.getFlatNumber());
        m.put("decidedBy", p.getDecidedBy());
        m.put("decisionNote", p.getDecisionNote());
        m.put("clearedBy", p.getClearedBy());
        m.put("clearedAt", p.getClearedAt());
        m.put("gate", p.getGate());
        m.put("createdAt", p.getCreatedAt());
        return m;
    }
}
