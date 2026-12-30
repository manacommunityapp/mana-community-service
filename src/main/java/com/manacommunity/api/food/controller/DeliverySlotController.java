package com.manacommunity.api.food.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.fresh.security.VendorAccess;
import com.manacommunity.api.food.entity.DeliverySlot;
import com.manacommunity.api.food.entity.DeliverySlotTemplate;
import com.manacommunity.api.food.repository.DeliverySlotTemplateRepository;
import com.manacommunity.api.food.service.DeliverySlotService;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/food/slots")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class DeliverySlotController {

    private final DeliverySlotService slotService;
    private final DeliverySlotTemplateRepository templateRepo;
    private final VendorAccess vendorAccess;

    @GetMapping
    public ResponseEntity<List<DeliverySlot>> getAvailableSlots(
            @RequestParam Long vendorId,
            @RequestParam Long communityId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return ResponseEntity.ok(slotService.getAvailableSlots(vendorId, communityId, date));
    }

    @GetMapping("/templates")
    public ResponseEntity<List<DeliverySlotTemplate>> getTemplates(
            @RequestParam Long vendorId, @RequestParam Long communityId) {
        return ResponseEntity.ok(templateRepo.findByVendorIdAndCommunityIdAndIsActiveTrue(vendorId, communityId));
    }

    @PostMapping("/templates")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','FOOD_OS_ADMIN','VENDOR','VENDOR_MANAGEMENT_ADMIN')")
    public ResponseEntity<DeliverySlotTemplate> createTemplate(@RequestBody DeliverySlotTemplate template,
            @AuthenticationPrincipal UserPrincipal principal) {
        vendorAccess.requireVendor(principal, template.getVendorId(), template.getCommunityId());
        template.setId(null); // always a new one
        template.setActive(true);
        return ResponseEntity.status(201).body(templateRepo.save(template));
    }

    @PutMapping("/templates/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN','FOOD_OS_ADMIN','VENDOR','VENDOR_MANAGEMENT_ADMIN')")
    public ResponseEntity<DeliverySlotTemplate> updateTemplate(@PathVariable Long id, @RequestBody DeliverySlotTemplate body,
            @AuthenticationPrincipal UserPrincipal principal) {
        return templateRepo.findById(id).map(t -> {
            vendorAccess.requireVendor(principal, t.getVendorId(), t.getCommunityId());
            t.setSlotStart(body.getSlotStart());
            t.setSlotEnd(body.getSlotEnd());
            t.setCapacity(body.getCapacity());
            t.setCutoffHours(body.getCutoffHours());
            t.setActive(body.isActive());
            return ResponseEntity.ok(templateRepo.save(t));
        }).orElse(ResponseEntity.notFound().build());
    }

    @PostMapping("/{id}/book")
    public ResponseEntity<Void> bookSlot(@PathVariable Long id) {
        slotService.bookSlot(id);
        return ResponseEntity.ok().build();
    }
}
