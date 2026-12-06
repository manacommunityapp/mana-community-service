package com.manacommunity.api.finance.office;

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
import java.util.List;

@RestController
@RequestMapping("/api/finance/offline-payments")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class OfflinePaymentController {

    private final OfflinePaymentService service;
    private final LoggedInUserService loggedInUserService;

    public record DecisionRequest(boolean approved, String note) {
    }

    /** The office sees every claim (filter by status); a resident sees their own. */
    @GetMapping
    public List<OfflinePaymentClaim> list(@RequestParam(required = false) OfflinePaymentClaim.Status status,
                                          @AuthenticationPrincipal UserPrincipal principal) {
        return service.list(loggedInUserService.resolve(principal), status);
    }

    @PostMapping
    public ResponseEntity<OfflinePaymentClaim> submit(@RequestBody OfflinePaymentService.Submission request,
                                                      @AuthenticationPrincipal UserPrincipal principal) {
        AppUser resident = loggedInUserService.resolve(principal);
        return ResponseEntity.status(HttpStatus.CREATED).body(service.submit(resident, request, LocalDate.now()));
    }

    @PutMapping("/{id}/decision")
    public OfflinePaymentClaim decide(@PathVariable Long id, @RequestBody DecisionRequest request,
                                      @AuthenticationPrincipal UserPrincipal principal) {
        return service.decide(loggedInUserService.resolve(principal), id, request.approved(), request.note());
    }
}
