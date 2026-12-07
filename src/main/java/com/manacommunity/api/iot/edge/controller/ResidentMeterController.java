package com.manacommunity.api.iot.edge.controller;

import com.manacommunity.api.iot.edge.service.ResidentMeterService;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;

/** The resident's own prepaid meter. */
@RestController
@RequestMapping("/api/meters/mine")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class ResidentMeterController {

    private final ResidentMeterService service;
    private final LoggedInUserService loggedInUserService;

    public record TopUp(BigDecimal amount) {
    }

    @GetMapping
    public List<ResidentMeterService.MeterView> mine(@AuthenticationPrincipal UserPrincipal principal) {
        return service.mine(loggedInUserService.resolve(principal));
    }

    @PostMapping("/{meterId}/recharge")
    public ResidentMeterService.MeterView recharge(@PathVariable Long meterId, @RequestBody TopUp request,
                                                   @AuthenticationPrincipal UserPrincipal principal) {
        return service.rechargeFromWallet(loggedInUserService.resolve(principal), meterId, request.amount());
    }
}
