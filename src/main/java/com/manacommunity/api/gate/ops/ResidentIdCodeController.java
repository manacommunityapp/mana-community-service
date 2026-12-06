package com.manacommunity.api.gate.ops;

import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;

@RestController
@RequestMapping("/api/gate/resident-id")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class ResidentIdCodeController {

    private final ResidentIdCodeService service;
    private final LoggedInUserService loggedInUserService;

    public record VerifyRequest(String code) {
    }

    /** The signed code to show at the gate; refresh it when it expires. */
    @GetMapping
    public ResidentIdCodeService.Issued mine(@AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return service.issue(user, Instant.now());
    }

    @PostMapping("/verify")
    public ResidentIdCodeService.Verified verify(@RequestBody VerifyRequest request,
                                                 @AuthenticationPrincipal UserPrincipal principal) {
        return service.verify(loggedInUserService.resolve(principal), request.code(), Instant.now());
    }
}
