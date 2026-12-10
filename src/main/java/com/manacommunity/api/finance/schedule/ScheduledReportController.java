package com.manacommunity.api.finance.schedule;

import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;

@RestController
@RequestMapping("/api/finance/report-schedules")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class ScheduledReportController {

    private final ScheduledReportService service;
    private final LoggedInUserService loggedInUserService;

    @GetMapping
    public ScheduledReportService.View view(@AuthenticationPrincipal UserPrincipal principal) {
        return service.view(loggedInUserService.resolve(principal));
    }

    @PostMapping
    public FinanceReportSchedule add(@RequestBody ScheduledReportService.Input input,
                                     @AuthenticationPrincipal UserPrincipal principal) {
        return service.add(loggedInUserService.resolve(principal), input, LocalDate.now());
    }

    @PostMapping("/{id}/send")
    public ResponseEntity<Void> sendNow(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal principal) {
        service.sendNow(loggedInUserService.resolve(principal), id, LocalDate.now());
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> remove(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal principal) {
        service.remove(loggedInUserService.resolve(principal), id);
        return ResponseEntity.noContent().build();
    }
}
