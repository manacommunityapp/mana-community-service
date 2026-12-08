package com.manacommunity.api.controller;

import com.manacommunity.api.dto.JewelleryDto;
import com.manacommunity.api.media.dto.PresignedUploadRequest;
import com.manacommunity.api.media.dto.PresignedUrlResponse;
import com.manacommunity.api.media.entity.MediaModule;
import com.manacommunity.api.media.entity.MediaType;
import com.manacommunity.api.media.service.MediaService;
import com.manacommunity.api.module.ModuleRequired;
import com.manacommunity.api.constants.ModuleConstants;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.service.JewelleryService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.service.LoggedInUserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/jewellery")
@RequiredArgsConstructor
public class JewelleryController {

    private final JewelleryService jewelleryService;
    private final LoggedInUserService loggedInUserService;
    private final MediaService mediaService;

    // ── Vendors ───────────────────────────────────────────────────

    @GetMapping("/vendors/nearby")
    @ModuleRequired(ModuleConstants.MODULE_JEWELLERY)
    public ResponseEntity<List<JewelleryDto.VendorResponse>> getNearbyVendors(
            @RequestParam(required = false) String area) {
        return ResponseEntity.ok(jewelleryService.getNearbyVendors(area));
    }

    @GetMapping("/vendors/me")
    @PreAuthorize("isAuthenticated()")
    @ModuleRequired(ModuleConstants.MODULE_JEWELLERY)
    public ResponseEntity<JewelleryDto.VendorResponse> getMyVendorProfile(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(jewelleryService.getMyVendorProfile(user));
    }

    @PostMapping("/vendors/register")
    @PreAuthorize("isAuthenticated()")
    @ModuleRequired(ModuleConstants.MODULE_JEWELLERY)
    public ResponseEntity<JewelleryDto.VendorResponse> registerVendor(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody JewelleryDto.RegisterVendorRequest req) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(jewelleryService.registerVendor(user, req));
    }

    /** Public storefront — used by the buyer vendor/[vendorId] screen. */
    @GetMapping("/vendors/{id}")
    @ModuleRequired(ModuleConstants.MODULE_JEWELLERY)
    public ResponseEntity<JewelleryDto.VendorResponse> getVendorById(
            @PathVariable Long id) {
        return ResponseEntity.ok(jewelleryService.getVendorById(id));
    }

    /** Query available consultation slots for a vendor on a specific date. */
    @GetMapping("/vendors/{id}/available-slots")
    @ModuleRequired(ModuleConstants.MODULE_JEWELLERY)
    public ResponseEntity<List<String>> getAvailableSlots(
            @PathVariable Long id,
            @RequestParam(required = false) @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) java.time.LocalDate date) {
        java.time.LocalDate targetDate = date != null ? date : java.time.LocalDate.now().plusDays(1);
        return ResponseEntity.ok(jewelleryService.getAvailableSlots(id, targetDate));
    }

    /** Merchant-facing: fetch appointments booked for the logged-in vendor. */
    @GetMapping("/vendor/appointments")
    @PreAuthorize("isAuthenticated()")
    @ModuleRequired(ModuleConstants.MODULE_JEWELLERY)
    public ResponseEntity<List<JewelleryDto.AppointmentResponse>> getVendorAppointments(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(jewelleryService.getVendorAppointments(user));
    }

    /** Merchant-facing: accept, confirm or mark complete an appointment. */
    @PatchMapping("/vendor/appointments/{id}/status")
    @PreAuthorize("isAuthenticated()")
    @ModuleRequired(ModuleConstants.MODULE_JEWELLERY)
    public ResponseEntity<Void> updateAppointmentStatus(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id,
            @RequestBody Map<String, String> body) {
        AppUser user = loggedInUserService.resolve(principal);
        jewelleryService.updateAppointmentStatus(user, id, body.get("status"));
        return ResponseEntity.noContent().build();
    }

    /** Admin-facing: verify and activate a jewellery vendor profile. */
    @PatchMapping("/vendors/{id}/verify")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN', 'MARKETPLACE_ADMIN', 'VENDOR_MANAGEMENT_ADMIN')")
    @ModuleRequired(ModuleConstants.MODULE_JEWELLERY)
    public ResponseEntity<JewelleryDto.VendorResponse> verifyVendor(
            @PathVariable Long id,
            @RequestBody(required = false) Map<String, Boolean> body) {
        boolean verified = body == null || Boolean.TRUE.equals(body.getOrDefault("verified", Boolean.TRUE));
        return ResponseEntity.ok(jewelleryService.verifyVendor(id, verified));
    }

    // ── Products ──────────────────────────────────────────────────

    @GetMapping("/products")
    @ModuleRequired(ModuleConstants.MODULE_JEWELLERY)
    public ResponseEntity<Page<JewelleryDto.ProductResponse>> getProducts(
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String material,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) Long vendorId,
            @PageableDefault(size = 20) Pageable pageable,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = principal != null ? loggedInUserService.resolve(principal) : null;
        if (vendorId != null && (category == null || category.isBlank()) && (material == null || material.isBlank())
                && (q == null || q.isBlank()) && (search == null || search.isBlank())) {
            return ResponseEntity.ok(jewelleryService.getVendorProducts(vendorId, pageable, user));
        }
        String effectiveQuery = (q != null && !q.isBlank()) ? q : search;
        return ResponseEntity.ok(jewelleryService.getProducts(category, material, effectiveQuery, pageable, user));
    }

    @GetMapping("/products/featured")
    @ModuleRequired(ModuleConstants.MODULE_JEWELLERY)
    public ResponseEntity<List<JewelleryDto.ProductResponse>> getFeaturedProducts(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = principal != null ? loggedInUserService.resolve(principal) : null;
        return ResponseEntity.ok(jewelleryService.getFeaturedProducts(user));
    }

    @GetMapping("/products/{id}")
    @ModuleRequired(ModuleConstants.MODULE_JEWELLERY)
    public ResponseEntity<JewelleryDto.ProductResponse> getProduct(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = principal != null ? loggedInUserService.resolve(principal) : null;
        return ResponseEntity.ok(jewelleryService.getProduct(id, user));
    }

    @GetMapping("/vendors/{vendorId}/products")
    @ModuleRequired(ModuleConstants.MODULE_JEWELLERY)
    public ResponseEntity<Page<JewelleryDto.ProductResponse>> getVendorProducts(
            @PathVariable Long vendorId,
            @PageableDefault(size = 20) Pageable pageable,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = principal != null ? loggedInUserService.resolve(principal) : null;
        return ResponseEntity.ok(jewelleryService.getVendorProducts(vendorId, pageable, user));
    }

    @PostMapping("/products")
    @PreAuthorize("isAuthenticated()")
    @ModuleRequired(ModuleConstants.MODULE_JEWELLERY)
    public ResponseEntity<JewelleryDto.ProductResponse> createProduct(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody JewelleryDto.CreateProductRequest req) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(jewelleryService.createProduct(user, req));
    }

    @PatchMapping("/products/{id}/status")
    @PreAuthorize("isAuthenticated()")
    @ModuleRequired(ModuleConstants.MODULE_JEWELLERY)
    public ResponseEntity<JewelleryDto.ProductResponse> updateProductStatus(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id,
            @RequestBody Map<String, String> body) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(jewelleryService.updateProductStatus(user, id, body.get("status")));
    }

    // ── Try-On ────────────────────────────────────────────────────

    /**
     * Step 1 of photo try-on flow: obtain a presigned S3 PUT URL.
     * The mobile app PUTs the photo directly to S3 (no app-server round-trip),
     * then passes the returned s3Key to POST /try-on/sessions/{id}/photo-jobs.
     *
     * The photo is stored under module=MARKETPLACE / subContext=JEWELLERY_TRYON.
     * The JewelleryPhotoWorker deletes source photos after 24 h (DPDP compliance).
     */
    @PostMapping("/try-on/uploads")
    @PreAuthorize("isAuthenticated()")
    @ModuleRequired(ModuleConstants.MODULE_JEWELLERY)
    public ResponseEntity<PresignedUrlResponse> requestPhotoUploadUrl(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);

        PresignedUploadRequest req = new PresignedUploadRequest();
        req.setModule(MediaModule.MARKETPLACE);
        req.setModuleId("jewellery-tryon");
        req.setCommunityId(user.getCommunity() != null ? user.getCommunity().getId() : 0L);
        req.setSubContext("JEWELLERY_TRYON");
        req.setMediaType(MediaType.IMAGE);
        req.setMimeType("image/jpeg");
        req.setOriginalFileName("tryon-source.jpg");
        req.setApprovalRequired(false);

        return ResponseEntity.ok(mediaService.generatePresignedUploadUrl(req, user.getId()));
    }

    @PostMapping("/try-on/sessions")
    @PreAuthorize("isAuthenticated()")
    @ModuleRequired(ModuleConstants.MODULE_JEWELLERY)
    public ResponseEntity<JewelleryDto.TryOnSessionResponse> startTryOnSession(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody JewelleryDto.StartTryOnRequest req) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(jewelleryService.startTryOnSession(user, req));
    }

    @PostMapping("/try-on/sessions/{sessionId}/photo-jobs")
    @PreAuthorize("isAuthenticated()")
    @ModuleRequired(ModuleConstants.MODULE_JEWELLERY)
    public ResponseEntity<JewelleryDto.PhotoJobResponse> submitPhotoJob(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long sessionId,
            @RequestBody Map<String, String> body) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(jewelleryService.submitPhotoJob(user, sessionId, body.get("sourceS3Key")));
    }

    @GetMapping("/try-on/photo-jobs/{jobId}")
    @PreAuthorize("isAuthenticated()")
    @ModuleRequired(ModuleConstants.MODULE_JEWELLERY)
    public ResponseEntity<JewelleryDto.PhotoJobResponse> getPhotoJobStatus(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long jobId) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(jewelleryService.getPhotoJobStatus(user, jobId));
    }

    @DeleteMapping("/try-on/photo-jobs/{jobId}")
    @PreAuthorize("isAuthenticated()")
    @ModuleRequired(ModuleConstants.MODULE_JEWELLERY)
    public ResponseEntity<Void> deletePhoto(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long jobId) {
        AppUser user = loggedInUserService.resolve(principal);
        jewelleryService.deletePhoto(user, jobId);
        return ResponseEntity.noContent().build();
    }

    // ── Wishlist ──────────────────────────────────────────────────

    @GetMapping("/wishlist")
    @PreAuthorize("isAuthenticated()")
    @ModuleRequired(ModuleConstants.MODULE_JEWELLERY)
    public ResponseEntity<List<JewelleryDto.WishlistItemResponse>> getWishlist(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(jewelleryService.getWishlist(user));
    }

    @PostMapping("/wishlist")
    @PreAuthorize("isAuthenticated()")
    @ModuleRequired(ModuleConstants.MODULE_JEWELLERY)
    public ResponseEntity<JewelleryDto.WishlistItemResponse> addToWishlist(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody JewelleryDto.AddToWishlistRequest req) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(jewelleryService.addToWishlist(user, req.getProductId()));
    }

    @PostMapping("/wishlist/{productId}")
    @PreAuthorize("isAuthenticated()")
    @ModuleRequired(ModuleConstants.MODULE_JEWELLERY)
    public ResponseEntity<JewelleryDto.WishlistItemResponse> addToWishlistByPath(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long productId) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(jewelleryService.addToWishlist(user, productId));
    }

    @DeleteMapping("/wishlist/{productId}")
    @PreAuthorize("isAuthenticated()")
    @ModuleRequired(ModuleConstants.MODULE_JEWELLERY)
    public ResponseEntity<Void> removeFromWishlist(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long productId) {
        AppUser user = loggedInUserService.resolve(principal);
        jewelleryService.removeFromWishlist(user, productId);
        return ResponseEntity.noContent().build();
    }

    // ── Appointments ──────────────────────────────────────────────

    @GetMapping("/appointments")
    @PreAuthorize("isAuthenticated()")
    @ModuleRequired(ModuleConstants.MODULE_JEWELLERY)
    public ResponseEntity<List<JewelleryDto.AppointmentResponse>> getMyAppointments(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(jewelleryService.getMyAppointments(user));
    }

    @PostMapping("/appointments")
    @PreAuthorize("isAuthenticated()")
    @ModuleRequired(ModuleConstants.MODULE_JEWELLERY)
    public ResponseEntity<JewelleryDto.AppointmentResponse> bookAppointment(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody JewelleryDto.CreateAppointmentRequest req) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(jewelleryService.bookAppointment(user, req));
    }

    @PatchMapping("/appointments/{id}/cancel")
    @PreAuthorize("isAuthenticated()")
    @ModuleRequired(ModuleConstants.MODULE_JEWELLERY)
    public ResponseEntity<Void> cancelAppointment(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id,
            @RequestBody(required = false) Map<String, String> body) {
        AppUser user = loggedInUserService.resolve(principal);
        String reason = body != null ? body.get("reason") : null;
        jewelleryService.cancelAppointment(user, id, reason);
        return ResponseEntity.noContent().build();
    }
}
