package com.manacommunity.api.gate.ops;

import com.manacommunity.api.hrm.entity.HrContractorPunch.Direction;
import com.manacommunity.api.hrm.service.ContractorWorkforceService;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** The gate's view of contractor crews: who is on the rolls, who is inside, and entry and exit. */
@RestController
@RequestMapping("/api/gate/crew")
@RequiredArgsConstructor
@PreAuthorize("hasAuthority('Manage Gate')")
public class ContractorCrewController {

    private final ContractorWorkforceService contractors;
    private final LoggedInUserService loggedInUserService;

    public record Punch(List<Long> workerIds, Direction direction) {
    }

    @GetMapping
    public ContractorWorkforceService.Roster roster(@AuthenticationPrincipal UserPrincipal principal) {
        return contractors.roster(loggedInUserService.resolve(principal));
    }

    @PostMapping("/punch")
    public ContractorWorkforceService.Roster punch(@RequestBody Punch punch,
                                                   @AuthenticationPrincipal UserPrincipal principal) {
        return contractors.punch(loggedInUserService.resolve(principal), punch.workerIds(), punch.direction());
    }
}
