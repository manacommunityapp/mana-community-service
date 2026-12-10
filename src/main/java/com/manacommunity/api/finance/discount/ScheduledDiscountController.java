package com.manacommunity.api.finance.discount;

import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/finance/scheduled-discounts")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class ScheduledDiscountController {

    private final ScheduledDiscountService service;
    private final LoggedInUserService loggedInUserService;

    @GetMapping
    public List<ScheduledDiscount> list(@AuthenticationPrincipal UserPrincipal principal) {
        return service.list(loggedInUserService.resolve(principal));
    }

    @PostMapping
    public ScheduledDiscount add(@RequestBody ScheduledDiscountService.Input input,
                                 @AuthenticationPrincipal UserPrincipal principal) {
        return service.add(loggedInUserService.resolve(principal), input);
    }

    @PostMapping("/{id}/cancel")
    public ScheduledDiscount cancel(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal principal) {
        return service.cancel(loggedInUserService.resolve(principal), id);
    }
}
