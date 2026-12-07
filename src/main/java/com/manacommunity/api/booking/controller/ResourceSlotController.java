package com.manacommunity.api.booking.controller;

import com.manacommunity.api.booking.entity.ResourceSlot;
import com.manacommunity.api.booking.service.ResourceSlotService;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** The slots an amenity's manager has set by hand. The bookable slots for a date are at {@code .../slots}. */
@RestController
@RequestMapping("/api/resource-booking/resources/{resourceId}/slot-settings")
@RequiredArgsConstructor
public class ResourceSlotController {

    private final ResourceSlotService service;
    private final LoggedInUserService loggedInUserService;

    public record SlotView(Long id, String dayOfWeek, String startTime, String endTime, String label) {
        static SlotView of(ResourceSlot s) {
            return new SlotView(s.getId(), s.getDayOfWeek() == null ? null : s.getDayOfWeek().name(),
                    s.getStartTime().toString(), s.getEndTime().toString(), s.getLabel());
        }
    }

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    public List<SlotView> list(@PathVariable Long resourceId) {
        return service.all(resourceId).stream().map(SlotView::of).toList();
    }

    @PutMapping
    @PreAuthorize("hasAuthority('Manage Resources')")
    public List<SlotView> replace(@PathVariable Long resourceId, @RequestBody List<ResourceSlotService.Input> slots,
                                  @AuthenticationPrincipal UserPrincipal principal) {
        return service.replace(loggedInUserService.resolve(principal), resourceId, slots).stream().map(SlotView::of).toList();
    }
}
