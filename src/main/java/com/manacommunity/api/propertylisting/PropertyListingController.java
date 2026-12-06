package com.manacommunity.api.propertylisting;

import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/property-listings")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class PropertyListingController {

    private final PropertyListingService service;
    private final LoggedInUserService loggedInUserService;

    @GetMapping
    public List<PropertyListing> search(@RequestParam(required = false) String kind,
                                        @RequestParam(required = false) BigDecimal minPrice,
                                        @RequestParam(required = false) BigDecimal maxPrice,
                                        @RequestParam(required = false) Integer minBedrooms,
                                        @RequestParam(required = false) String furnishing,
                                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate availableBy,
                                        @RequestParam(required = false) String q,
                                        @AuthenticationPrincipal UserPrincipal principal) {
        return service.search(loggedInUserService.resolve(principal),
                new PropertyListingService.Filter(kind, minPrice, maxPrice, minBedrooms, furnishing, availableBy, q));
    }

    @GetMapping("/mine")
    public List<PropertyListing> mine(@AuthenticationPrincipal UserPrincipal principal) {
        return service.mine(loggedInUserService.resolve(principal));
    }

    @PostMapping
    public ResponseEntity<PropertyListing> create(@RequestBody PropertyListingService.Input input,
                                                  @AuthenticationPrincipal UserPrincipal principal) {
        AppUser owner = loggedInUserService.resolve(principal);
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(owner, input, LocalDate.now()));
    }

    @PutMapping("/{id}")
    public PropertyListing update(@PathVariable Long id, @RequestBody PropertyListingService.Input input,
                                  @AuthenticationPrincipal UserPrincipal principal) {
        return service.update(loggedInUserService.resolve(principal), id, input, LocalDate.now());
    }

    @PutMapping("/{id}/close")
    public PropertyListing close(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal principal) {
        return service.close(loggedInUserService.resolve(principal), id);
    }
}
