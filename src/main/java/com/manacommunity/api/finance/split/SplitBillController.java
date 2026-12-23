package com.manacommunity.api.finance.split;

import com.manacommunity.api.finance.split.SplitBillService.*;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Split an expense with neighbours or flatmates. */
@RestController
@RequestMapping("/api/v1/split")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class SplitBillController {

    private final SplitBillService service;
    private final LoggedInUserService loggedInUserService;

    @GetMapping("/my-splits")
    public List<SplitView> mine(@AuthenticationPrincipal UserPrincipal principal) {
        return service.mine(loggedInUserService.resolve(principal));
    }

    @PostMapping("/create")
    public ResponseEntity<SplitView> create(@RequestBody CreateRequest request, @AuthenticationPrincipal UserPrincipal principal) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(loggedInUserService.resolve(principal), request));
    }

    @PostMapping("/{splitId}/settle")
    public SettleResult settle(@PathVariable Long splitId, @RequestBody SettleRequest request,
                               @AuthenticationPrincipal UserPrincipal principal) {
        return service.paymentLink(splitId, loggedInUserService.resolve(principal), request);
    }

    @PostMapping("/{splitId}/members/{memberId}/received")
    public SplitView received(@PathVariable Long splitId, @PathVariable String memberId,
                              @AuthenticationPrincipal UserPrincipal principal) {
        return service.markReceived(splitId, memberId, loggedInUserService.resolve(principal));
    }

    @DeleteMapping("/{splitId}")
    public ResponseEntity<Void> delete(@PathVariable Long splitId, @AuthenticationPrincipal UserPrincipal principal) {
        service.delete(splitId, loggedInUserService.resolve(principal));
        return ResponseEntity.noContent().build();
    }
}
