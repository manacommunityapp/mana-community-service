package com.manacommunity.api.finance.requisition;

import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/finance/requisitions")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','ESTATE_MANAGER','FACILITY_MANAGER',"
        + "'TREASURER','SECRETARY','PRESIDENT','ACCOUNTANT','MANAGER','STAFF')")
public class PurchaseRequisitionController {

    private final PurchaseRequisitionService service;
    private final LoggedInUserService loggedInUserService;

    @GetMapping
    public List<PurchaseRequisition> list(@AuthenticationPrincipal UserPrincipal principal) {
        return service.list(community(caller(principal)));
    }

    @PostMapping
    public PurchaseRequisition raise(@RequestBody PurchaseRequisitionService.Input input,
                                     @AuthenticationPrincipal UserPrincipal principal) {
        AppUser caller = caller(principal);
        return service.raise(community(caller), caller, input);
    }

    @PostMapping("/{id}/decision")
    public PurchaseRequisition decide(@PathVariable Long id, @RequestBody Map<String, Object> body,
                                      @AuthenticationPrincipal UserPrincipal principal) {
        AppUser caller = caller(principal);
        return service.decide(community(caller), id, caller, Boolean.TRUE.equals(body.get("approved")),
                body.get("comment") == null ? null : body.get("comment").toString());
    }

    @PostMapping("/{id}/purchase-order")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN','ESTATE_MANAGER','FACILITY_MANAGER','TREASURER')")
    public PurchaseRequisition order(@PathVariable Long id, @RequestBody PurchaseRequisitionService.OrderInput input,
                                     @AuthenticationPrincipal UserPrincipal principal) {
        return service.order(community(caller(principal)), id, input);
    }

    private AppUser caller(UserPrincipal principal) {
        return loggedInUserService.resolve(principal);
    }

    private static Long community(AppUser caller) {
        if (caller.getCommunity() == null) {
            throw new AccessDeniedException("You are not linked to a community.");
        }
        return caller.getCommunity().getId();
    }
}
