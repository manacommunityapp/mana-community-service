package com.manacommunity.api.rbac.review;

import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/** Reviews of who holds which role. Administrators see and decide those of their own society. */
@RestController
@RequestMapping("/api/access-reviews")
@PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','COMMUNITY_ADMIN')")
@RequiredArgsConstructor
public class AccessReviewController {

    /** @param dueOn the last day to decide; two weeks from now when absent */
    public record Start(LocalDate dueOn) {
    }

    /** @param keep false takes away what the items are about */
    public record Decide(List<Long> items, boolean keep) {
    }

    /** @param everyMonths 3, 6 or 12; null for no reviews by themselves */
    public record Schedule(Integer everyMonths) {
    }

    private final AccessReviewService reviews;
    private final LoggedInUserService signedIn;

    @GetMapping
    public AccessReviewOverview overview(@AuthenticationPrincipal UserPrincipal principal) {
        return reviews.overview(signedIn.resolve(principal));
    }

    @PostMapping
    public AccessReviewOverview start(@RequestBody Start wanted, @AuthenticationPrincipal UserPrincipal principal) {
        return reviews.start(signedIn.resolve(principal), wanted.dueOn());
    }

    @PutMapping("/schedule")
    public AccessReviewOverview schedule(@RequestBody Schedule wanted, @AuthenticationPrincipal UserPrincipal principal) {
        return reviews.schedule(signedIn.resolve(principal), wanted.everyMonths());
    }

    @GetMapping("/{id}/items")
    public List<AccessReviewItemResponse> items(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal principal) {
        return reviews.items(signedIn.resolve(principal), id);
    }

    @PostMapping("/{id}/decisions")
    public AccessReviewOverview decide(@PathVariable Long id, @RequestBody Decide made,
                                       @AuthenticationPrincipal UserPrincipal principal) {
        return reviews.decide(signedIn.resolve(principal), id, made.items(), made.keep());
    }

    @PostMapping("/{id}/finish")
    public AccessReviewOverview finish(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal principal) {
        return reviews.finish(signedIn.resolve(principal), id);
    }
}
