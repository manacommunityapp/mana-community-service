package com.manacommunity.api.rbac.request;

import com.manacommunity.api.dto.PagedResponse;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/** Asking for a role is open to everyone signed in; deciding is for the society's administrators. */
@RestController
@RequestMapping("/api/access-requests")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class AccessRequestController {

    private static final String ADMINISTRATORS = "hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN')";

    public record Ask(String role, String reason, LocalDate until) {
    }

    /**
     * @param until     the last day to give the role for; when absent, the day that was asked for
     * @param permanent true to give it without an end date although a day was asked for
     */
    public record Decision(String note, LocalDate until, boolean permanent) {
    }

    private static final Decision PLAIN = new Decision(null, null, false);

    private final AccessRequestService requests;
    private final LoggedInUserService signedIn;

    @GetMapping("/roles")
    public List<String> roles(@AuthenticationPrincipal UserPrincipal principal) {
        return requests.options(signedIn.resolve(principal));
    }

    @GetMapping("/mine")
    public List<AccessRequestResponse> mine(@AuthenticationPrincipal UserPrincipal principal) {
        return requests.mine(signedIn.resolve(principal));
    }

    @PostMapping
    public AccessRequestResponse ask(@RequestBody Ask ask, @AuthenticationPrincipal UserPrincipal principal) {
        return requests.ask(signedIn.resolve(principal), ask.role(), ask.reason(), ask.until());
    }

    @PostMapping("/{id}/withdraw")
    public AccessRequestResponse withdraw(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal principal) {
        return requests.withdraw(signedIn.resolve(principal), id);
    }

    @GetMapping
    @PreAuthorize(ADMINISTRATORS)
    public PagedResponse<AccessRequestResponse> inSociety(@RequestParam(defaultValue = "true") boolean open,
                                                          @RequestParam(defaultValue = "0") int page,
                                                          @RequestParam(defaultValue = "25") int size,
                                                          @AuthenticationPrincipal UserPrincipal principal) {
        return requests.inSociety(signedIn.resolve(principal), open, page, size);
    }

    @PostMapping("/{id}/approve")
    @PreAuthorize(ADMINISTRATORS)
    public AccessRequestResponse approve(@PathVariable Long id, @RequestBody(required = false) Decision decision,
                                         @AuthenticationPrincipal UserPrincipal principal) {
        Decision made = decision == null ? PLAIN : decision;
        return requests.approve(signedIn.resolve(principal), id, made.note(), made.until(), made.permanent());
    }

    @PostMapping("/{id}/decline")
    @PreAuthorize(ADMINISTRATORS)
    public AccessRequestResponse decline(@PathVariable Long id, @RequestBody(required = false) Decision decision,
                                         @AuthenticationPrincipal UserPrincipal principal) {
        return requests.decline(signedIn.resolve(principal), id, decision == null ? null : decision.note());
    }
}
