package com.manacommunity.api.finance.gst;

import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/finance/gst-rates")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class GstRateController {

    private final GstRateService service;
    private final LoggedInUserService loggedInUserService;

    @GetMapping
    public List<GstRate> list(@AuthenticationPrincipal UserPrincipal principal) {
        return service.list(loggedInUserService.resolve(principal));
    }

    @PostMapping
    public GstRate save(@RequestBody GstRateService.Input input, @AuthenticationPrincipal UserPrincipal principal) {
        return service.save(loggedInUserService.resolve(principal), input);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal principal) {
        service.delete(loggedInUserService.resolve(principal), id);
        return ResponseEntity.noContent().build();
    }
}
