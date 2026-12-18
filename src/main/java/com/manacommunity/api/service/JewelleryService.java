package com.manacommunity.api.service;

import com.manacommunity.api.dto.JewelleryDto;
import com.manacommunity.api.user.model.AppUser;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;

public interface JewelleryService {

    // Vendor
    JewelleryDto.VendorResponse registerVendor(AppUser user, JewelleryDto.RegisterVendorRequest req);
    JewelleryDto.VendorResponse updateMyVendorProfile(AppUser user, JewelleryDto.UpdateVendorProfileRequest req);
    JewelleryDto.VendorResponse getMyVendorProfile(AppUser user);
    List<JewelleryDto.VendorResponse> getNearbyVendors(String area);
    /** Admin-facing: list all jewellery vendors, optionally filtered by verification status. */
    List<JewelleryDto.VendorResponse> getAllVendors(String verificationStatus);
    /** Public storefront: single vendor by id. */
    JewelleryDto.VendorResponse getVendorById(Long id);
    /** Merchant-facing: appointments booked with the caller's vendor profile. */
    List<JewelleryDto.AppointmentResponse> getVendorAppointments(AppUser user);
    /** Merchant-facing: update appointment status (CONFIRMED / COMPLETED / CANCELLED). */
    void updateAppointmentStatus(AppUser user, Long appointmentId, String status);
    /** Admin/Vendor verification and activation. */
    JewelleryDto.VendorResponse verifyVendor(Long vendorId, boolean verified);

    // Products
    Page<JewelleryDto.ProductResponse> getProducts(String category, String material, String q, Pageable pageable, AppUser user);
    default Page<JewelleryDto.ProductResponse> getProducts(
            String category, String material, String purity, String occasion,
            java.math.BigDecimal maxPrice, String sort, String q, Pageable pageable, AppUser user) {
        return getProducts(category, material, purity, occasion, null, maxPrice, sort, q, pageable, user);
    }
    default Page<JewelleryDto.ProductResponse> getProducts(
            String category, String material, String purity, String occasion, String style,
            java.math.BigDecimal maxPrice, String sort, String q, Pageable pageable, AppUser user) {
        return getProducts(category, material, q, pageable, user);
    }
    JewelleryDto.CatalogFiltersResponse getCatalogFilters();
    List<JewelleryDto.ProductResponse> getFeaturedProducts(AppUser user);
    JewelleryDto.ProductResponse getProduct(Long id, AppUser user);
    Page<JewelleryDto.ProductResponse> getVendorProducts(Long vendorId, Pageable pageable, AppUser user);
    JewelleryDto.ProductResponse createProduct(AppUser user, JewelleryDto.CreateProductRequest req);
    JewelleryDto.ProductResponse updateProduct(AppUser user, Long productId, JewelleryDto.CreateProductRequest req);
    JewelleryDto.ProductResponse updateProductStatus(AppUser user, Long productId, String status);
    void deleteProduct(AppUser user, Long productId);

    // Try-On
    JewelleryDto.TryOnSessionResponse startTryOnSession(AppUser user, JewelleryDto.StartTryOnRequest req);
    JewelleryDto.PhotoJobResponse submitPhotoJob(AppUser user, Long sessionId, String sourceS3Key);
    JewelleryDto.PhotoJobResponse getPhotoJobStatus(AppUser user, Long jobId);
    void deletePhoto(AppUser user, Long jobId);

    // Wishlist
    List<JewelleryDto.WishlistItemResponse> getWishlist(AppUser user);
    JewelleryDto.WishlistItemResponse addToWishlist(AppUser user, Long productId);
    void removeFromWishlist(AppUser user, Long productId);

    // Appointments
    List<JewelleryDto.AppointmentResponse> getMyAppointments(AppUser user);
    JewelleryDto.AppointmentResponse bookAppointment(AppUser user, JewelleryDto.CreateAppointmentRequest req);
    void cancelAppointment(AppUser user, Long appointmentId, String reason);
    List<String> getAvailableSlots(Long vendorId, java.time.LocalDate date);

    // Enquiries
    JewelleryDto.EnquiryResponse createEnquiry(AppUser user, JewelleryDto.CreateEnquiryRequest req);
    List<JewelleryDto.EnquiryResponse> getMyEnquiries(AppUser user);
    List<JewelleryDto.EnquiryResponse> getVendorEnquiries(AppUser user);
    void updateEnquiryStatus(AppUser user, Long enquiryId, String status);
}
