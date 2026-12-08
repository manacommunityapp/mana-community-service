package com.manacommunity.api.finance.cod;

import com.manacommunity.api.finance.office.FinanceOffice;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;

@RestController
@RequestMapping("/api/finance/cod")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class CodCollectionController {

    private final CodCollectionService codCollectionService;
    private final LoggedInUserService loggedInUserService;

    public record RemitRequest(List<Long> recordIds, BigDecimal cashHandedIn, String notes) {}

    public record DepositRequest(List<Long> recordIds, String bankDepositRef, String notes) {}

    @GetMapping("/summary")
    public CodCollectionService.CodSummary summary(
            @RequestParam(required = false) CodCollectionRecord.Status status,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long communityId = FinanceOffice.require(loggedInUserService.resolve(principal));
        return codCollectionService.summary(communityId, status);
    }

    @PostMapping("/remit")
    public CodCollectionService.RemitResult remit(
            @RequestBody RemitRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser office = loggedInUserService.resolve(principal);
        Long communityId = FinanceOffice.require(office);
        return codCollectionService.remitRiderBatch(
                communityId, request.recordIds(), request.cashHandedIn(), office.getFullName(), request.notes());
    }

    @PostMapping("/deposit-bank")
    public CodCollectionService.DepositResult depositToBank(
            @RequestBody DepositRequest request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser office = loggedInUserService.resolve(principal);
        Long communityId = FinanceOffice.require(office);
        return codCollectionService.depositToBank(
                communityId, request.recordIds(), request.bankDepositRef(), request.notes());
    }
}
