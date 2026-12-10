package com.manacommunity.api.finance.posting;

import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;

@RestController
@RequestMapping("/api/finance/posting-accounts")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class PostingAccountsController {

    private final RegisterPostingService service;
    private final LoggedInUserService loggedInUserService;

    @GetMapping
    public RegisterPostingService.View view(@AuthenticationPrincipal UserPrincipal principal) {
        return service.view(loggedInUserService.resolve(principal));
    }

    @PostMapping
    public PostingAccounts save(@RequestBody RegisterPostingService.Input input,
                                @AuthenticationPrincipal UserPrincipal principal) {
        return service.save(loggedInUserService.resolve(principal), input, LocalDate.now());
    }
}
