package com.manacommunity.api.safety.rounds;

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
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping({"/api/guard/patrol", "/api/security/patrol"})
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class PatrolRoundController {

    private final PatrolRoundService service;
    private final LoggedInUserService loggedInUserService;

    public record StartRequest(Long guardId, String routeName) {
    }

    public record CheckpointRequest(String checkpointName, Double latitude, Double longitude, String notes) {
    }

    public record CompleteRequest(String summary) {
    }

    public record SkipRequest(Long checkpointId) {
    }

    @GetMapping
    public List<Map<String, Object>> list(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @AuthenticationPrincipal UserPrincipal principal) {
        return service.list(user(principal), date);
    }

    @PostMapping
    public ResponseEntity<Map<String, Object>> start(@RequestBody StartRequest request,
                                                     @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(service.startForWeb(user(principal), request.guardId(), request.routeName()));
    }

    @PutMapping("/{id}/checkpoint")
    public Map<String, Object> checkpoint(@PathVariable Long id, @RequestBody CheckpointRequest request,
                                          @AuthenticationPrincipal UserPrincipal principal) {
        return service.logCheckpoint(user(principal), id, request.checkpointName(), request.latitude(),
                request.longitude(), request.notes());
    }

    @PutMapping("/{id}/complete")
    public Map<String, Object> complete(@PathVariable Long id, @RequestBody(required = false) CompleteRequest request,
                                        @AuthenticationPrincipal UserPrincipal principal) {
        return service.complete(user(principal), id, request == null ? null : request.summary());
    }

    @PostMapping("/start")
    public Map<String, Object> startSession(@AuthenticationPrincipal UserPrincipal principal) {
        return service.startSession(user(principal));
    }

    @PostMapping("/{id}/end")
    public ResponseEntity<Void> end(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal principal) {
        service.complete(user(principal), id, null);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/skip")
    public ResponseEntity<Void> skip(@RequestBody SkipRequest request,
                                     @AuthenticationPrincipal UserPrincipal principal) {
        service.skip(user(principal), request.checkpointId());
        return ResponseEntity.noContent().build();
    }

    private AppUser user(UserPrincipal principal) {
        return loggedInUserService.resolve(principal);
    }
}
