package com.manacommunity.api.finance.office;

import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/finance/bulk-credits")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class BulkCreditController {

    private final BulkCreditService service;
    private final LoggedInUserService loggedInUserService;

    public record Upload(String csv) {
    }

    @PostMapping("/preview")
    public BulkCreditService.Preview preview(@RequestBody Upload upload,
                                             @AuthenticationPrincipal UserPrincipal principal) {
        return service.preview(loggedInUserService.resolve(principal), upload.csv());
    }

    @PostMapping
    public BulkCreditService.Preview upload(@RequestBody Upload upload,
                                            @AuthenticationPrincipal UserPrincipal principal) {
        return service.upload(loggedInUserService.resolve(principal), upload.csv());
    }
}
