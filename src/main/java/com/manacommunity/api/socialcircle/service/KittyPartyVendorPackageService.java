package com.manacommunity.api.socialcircle.service;

import com.manacommunity.api.model.Community;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.socialcircle.dto.KittyPartyVendorPackageDtos.*;
import com.manacommunity.api.socialcircle.entity.KittyPartyCircle;
import com.manacommunity.api.socialcircle.entity.KittyPartyEvent;
import com.manacommunity.api.socialcircle.entity.KittyPartyVendorBooking;
import com.manacommunity.api.socialcircle.entity.KittyPartyVendorPackage;
import com.manacommunity.api.socialcircle.repository.KittyPartyCircleRepository;
import com.manacommunity.api.socialcircle.repository.KittyPartyEventRepository;
import com.manacommunity.api.socialcircle.repository.KittyPartyVendorBookingRepository;
import com.manacommunity.api.socialcircle.repository.KittyPartyVendorPackageRepository;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class KittyPartyVendorPackageService {

    private final KittyPartyVendorPackageRepository packageRepository;
    private final KittyPartyCircleRepository circleRepository;
    private final CommunityRepository communityRepository;

    @Autowired(required = false)
    private KittyPartyVendorBookingRepository bookingRepository;

    @Autowired(required = false)
    private KittyPartyEventRepository eventRepository;

    @Autowired(required = false)
    private KittyPartyAuthorizationService authorizationService;

    @Transactional
    public List<VendorPackageResponse> getPackagesForCircle(Long circleId, String category) {
        KittyPartyCircle circle = circleRepository.findByIdAndDeletedAtIsNull(circleId)
                .orElseThrow(() -> new IllegalArgumentException("Circle not found with id: " + circleId));

        Long communityId = circle.getCommunity().getId();
        ensureDefaultPackagesSeeded(circle.getCommunity());

        List<KittyPartyVendorPackage> packages;
        if (category != null && !category.isBlank() && !"ALL".equalsIgnoreCase(category)) {
            packages = packageRepository.findByCommunityIdAndCategoryAndIsActiveTrueOrderByRatingDesc(communityId, category.toUpperCase());
        } else {
            packages = packageRepository.findByCommunityIdAndIsActiveTrueOrderByRatingDesc(communityId);
        }

        return packages.stream().map(this::toResponse).collect(Collectors.toList());
    }

    @Transactional
    public VendorPackageResponse createPackage(Long communityId, CreateVendorPackageRequest request) {
        Community community = communityRepository.findById(communityId)
                .orElseThrow(() -> new IllegalArgumentException("Community not found with id: " + communityId));

        KittyPartyVendorPackage pkg = KittyPartyVendorPackage.builder()
                .community(community)
                .category(request.getCategory().toUpperCase())
                .packageName(request.getPackageName().trim())
                .description(request.getDescription())
                .priceRange(request.getPriceRange())
                .unitPrice(request.getUnitPrice())
                .pricingUnit(request.getPricingUnit() != null ? request.getPricingUnit().trim().toUpperCase() : "FIXED")
                .gstRate(request.getGstRate() != null ? request.getGstRate() : BigDecimal.ZERO)
                .platformFeePercent(request.getPlatformFeePercent() != null ? request.getPlatformFeePercent() : BigDecimal.ZERO)
                .hsnSacCode(request.getHsnSacCode())
                .contactPerson(request.getContactPerson())
                .contactPhone(request.getContactPhone())
                .sampleMenu(request.getSampleMenu())
                .rating(request.getRating() != null ? request.getRating() : BigDecimal.valueOf(4.80))
                .isActive(true)
                .build();

        KittyPartyVendorPackage saved = packageRepository.save(pkg);
        log.info("Created party vendor package id={} communityId={}", saved.getId(), communityId);
        return toResponse(saved);
    }

    @Transactional
    public VendorBookingResponse createBooking(Long circleId, Long packageId, AppUser user, CreateVendorBookingRequest request) {
        if (bookingRepository == null) {
            throw new IllegalStateException("Vendor booking repository is unavailable");
        }
        if (authorizationService != null) {
            authorizationService.assertCircleMember(circleId, user.getId());
        }

        KittyPartyCircle circle = circleRepository.findByIdAndDeletedAtIsNull(circleId)
                .orElseThrow(() -> new IllegalArgumentException("Circle not found with id: " + circleId));

        KittyPartyVendorPackage pkg = packageRepository.findById(packageId)
                .orElseThrow(() -> new IllegalArgumentException("Package not found with id: " + packageId));

        if (!Boolean.TRUE.equals(pkg.getIsActive())) {
            throw new IllegalStateException("This vendor package is currently inactive");
        }
        if (!pkg.getCommunity().getId().equals(circle.getCommunity().getId())) {
            throw new SecurityException("Vendor package does not belong to this circle's community");
        }
        if (pkg.getUnitPrice() == null || pkg.getUnitPrice().compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalStateException("Package does not have fixed pricing configured; please use the inquiry flow");
        }

        int guests = (request != null && request.getGuestCount() != null && request.getGuestCount() > 0)
                ? request.getGuestCount()
                : 1;

        BigDecimal baseAmount = "PER_GUEST".equalsIgnoreCase(pkg.getPricingUnit())
                ? pkg.getUnitPrice().multiply(BigDecimal.valueOf(guests))
                : pkg.getUnitPrice();
        baseAmount = baseAmount.setScale(2, RoundingMode.HALF_UP);

        BigDecimal gstRate = pkg.getGstRate() != null ? pkg.getGstRate() : BigDecimal.ZERO;
        BigDecimal taxAmount = baseAmount.multiply(gstRate)
                .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);

        BigDecimal feePct = pkg.getPlatformFeePercent() != null ? pkg.getPlatformFeePercent() : BigDecimal.ZERO;
        BigDecimal platformFeeAmount = baseAmount.multiply(feePct)
                .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);

        BigDecimal totalAmount = baseAmount.add(taxAmount).add(platformFeeAmount);

        KittyPartyEvent kittyEvent = null;
        if (request != null && request.getKittyEventId() != null && eventRepository != null) {
            kittyEvent = eventRepository.findById(request.getKittyEventId())
                    .filter(ev -> ev.getCircle().getId().equals(circleId))
                    .orElseThrow(() -> new IllegalArgumentException("Kitty event not found in this circle"));
        }

        KittyPartyVendorBooking booking = KittyPartyVendorBooking.builder()
                .circle(circle)
                .kittyEvent(kittyEvent)
                .vendorPackage(pkg)
                .community(circle.getCommunity())
                .bookedBy(user)
                .vendor(pkg.getVendor())
                .guestCount(guests)
                .eventDate(request != null ? request.getEventDate() : null)
                .baseAmount(baseAmount)
                .taxAmount(taxAmount)
                .platformFeeAmount(platformFeeAmount)
                .totalAmount(totalAmount)
                .status("PENDING_PAYMENT")
                .paymentStatus("PENDING")
                .notes(request != null ? request.getNotes() : null)
                .build();

        KittyPartyVendorBooking saved = bookingRepository.save(booking);
        log.info("Created vendor package booking id={} circleId={} packageId={} total={}",
                saved.getId(), circleId, packageId, totalAmount);
        return toBookingResponse(saved);
    }

    @Transactional(readOnly = true)
    public List<VendorBookingResponse> getBookingsForCircle(Long circleId, AppUser user) {
        if (bookingRepository == null) {
            return List.of();
        }
        if (authorizationService != null) {
            authorizationService.assertCircleMember(circleId, user.getId());
        }
        return bookingRepository.findByCircleIdOrderByCreatedAtDesc(circleId).stream()
                .map(this::toBookingResponse)
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public VendorBookingResponse getBooking(Long bookingId, AppUser user) {
        if (bookingRepository == null) {
            throw new IllegalStateException("Vendor booking repository is unavailable");
        }
        KittyPartyVendorBooking booking = bookingRepository.findById(bookingId)
                .orElseThrow(() -> new IllegalArgumentException("Vendor booking not found with id: " + bookingId));
        if (authorizationService != null) {
            authorizationService.assertCircleMember(booking.getCircle().getId(), user.getId());
        } else if (!booking.getBookedBy().getId().equals(user.getId())) {
            throw new SecurityException("Access denied to vendor booking");
        }
        return toBookingResponse(booking);
    }

    @Transactional
    public Map<String, Object> inquirePackage(AppUser user, InquireVendorPackageRequest request) {
        KittyPartyVendorPackage pkg = packageRepository.findById(request.getPackageId())
                .orElseThrow(() -> new IllegalArgumentException("Package not found with id: " + request.getPackageId()));

        log.info("Vendor inquiry received for package id='{}' from resident id='{}' phone='{}'",
                pkg.getId(), user.getId(), user.getPhone());

        return Map.of(
                "success", true,
                "message", "Inquiry sent to " + pkg.getContactPerson() + " (" + pkg.getPackageName() + "). They will connect shortly.",
                "contactPhone", pkg.getContactPhone() != null ? pkg.getContactPhone() : "",
                "contactPerson", pkg.getContactPerson() != null ? pkg.getContactPerson() : ""
        );
    }

    private void ensureDefaultPackagesSeeded(Community community) {
        if (packageRepository.existsByCommunityId(community.getId())) {
            return;
        }

        List<KittyPartyVendorPackage> defaults = List.of(
                KittyPartyVendorPackage.builder()
                        .community(community)
                        .category("CATERING")
                        .packageName("Royal Chaat & High Tea Spread")
                        .description("Artisan street chaats, paneer tikka skewers, mini samosas, masala chai & filter coffee station.")
                        .priceRange("₹450 - ₹650 / guest")
                        .unitPrice(new BigDecimal("550.00"))
                        .pricingUnit("PER_GUEST")
                        .gstRate(new BigDecimal("5.00"))
                        .contactPerson("Chef Rajesh Gourmet")
                        .contactPhone("+91 98765 43210")
                        .sampleMenu("Pani Puri Shots, Dahi Bhalla, Paneer Tikka, Mini Samosa, Gulab Jamun, Kulhad Chai")
                        .rating(BigDecimal.valueOf(4.90))
                        .isActive(true)
                        .build(),

                KittyPartyVendorPackage.builder()
                        .community(community)
                        .category("CAKES_DESSERTS")
                        .packageName("Celebration Theme Cakes & Dessert Table")
                        .description("Custom fondant or buttercream themed cakes, macarons, cupcakes, and dessert shooters.")
                        .priceRange("₹1,200 - ₹2,500 fixed")
                        .unitPrice(new BigDecimal("1800.00"))
                        .pricingUnit("FIXED")
                        .gstRate(new BigDecimal("5.00"))
                        .contactPerson("Sugar & Spice Studio")
                        .contactPhone("+91 98765 11223")
                        .sampleMenu("Custom 1.5kg Red Velvet Cake, 12 Belgian Truffle Cupcakes, 12 Mango Panna Cotta Shooters")
                        .rating(BigDecimal.valueOf(4.85))
                        .isActive(true)
                        .build(),

                KittyPartyVendorPackage.builder()
                        .community(community)
                        .category("BALLOON_DECOR")
                        .packageName("Pastel Balloon Garland & Photo Backdrop")
                        .description("Luxury organic balloon arch, personalized acrylic ring backdrop, fairy lights & photo props.")
                        .priceRange("₹2,500 - ₹4,500 fixed")
                        .unitPrice(new BigDecimal("3500.00"))
                        .pricingUnit("FIXED")
                        .gstRate(new BigDecimal("18.00"))
                        .contactPerson("DreamParty Decorators")
                        .contactPhone("+91 98765 33445")
                        .sampleMenu("6ft Organic Balloon Arch, LED Neon Sign, Custom Selfie Photo Props")
                        .rating(BigDecimal.valueOf(4.80))
                        .isActive(true)
                        .build(),

                KittyPartyVendorPackage.builder()
                        .community(community)
                        .category("EMCEE_ENTERTAINMENT")
                        .packageName("Live Housie Host & Party Anchor")
                        .description("Professional interactive host for Tambola, music games, trivia, and ice-breakers with wireless mic & sound.")
                        .priceRange("₹3,000 / event")
                        .unitPrice(new BigDecimal("3000.00"))
                        .pricingUnit("FIXED")
                        .gstRate(new BigDecimal("18.00"))
                        .contactPerson("Anchor Priya V")
                        .contactPhone("+91 98765 55667")
                        .sampleMenu("2-hour entertaining engagement, 90-ball Tambola caller, dance party playlist")
                        .rating(BigDecimal.valueOf(4.95))
                        .isActive(true)
                        .build(),

                KittyPartyVendorPackage.builder()
                        .community(community)
                        .category("PHOTOGRAPHY")
                        .packageName("Party Memories Photo & Reel Package")
                        .description("Candid photographer + 1 edited Instagram reel, all high-res digital photos delivered within 24h.")
                        .priceRange("₹3,500 fixed")
                        .unitPrice(new BigDecimal("3500.00"))
                        .pricingUnit("FIXED")
                        .gstRate(new BigDecimal("18.00"))
                        .contactPerson("Aperture Studios")
                        .contactPhone("+91 98765 77889")
                        .sampleMenu("2-hour candid coverage, 50 edited portraits, 1 trending Instagram Reel")
                        .rating(BigDecimal.valueOf(4.75))
                        .isActive(true)
                        .build()
        );

        packageRepository.saveAll(defaults);
        log.info("Seeded 5 default party vendor packages for community id={}", community.getId());
    }

    private VendorPackageResponse toResponse(KittyPartyVendorPackage p) {
        return VendorPackageResponse.builder()
                .id(p.getId())
                .communityId(p.getCommunity().getId())
                .vendorId(p.getVendor() != null ? p.getVendor().getId() : null)
                .category(p.getCategory())
                .packageName(p.getPackageName())
                .description(p.getDescription())
                .priceRange(p.getPriceRange())
                .unitPrice(p.getUnitPrice())
                .pricingUnit(p.getPricingUnit())
                .gstRate(p.getGstRate())
                .platformFeePercent(p.getPlatformFeePercent())
                .hsnSacCode(p.getHsnSacCode())
                .contactPerson(p.getContactPerson())
                .contactPhone(p.getContactPhone())
                .sampleMenu(p.getSampleMenu())
                .rating(p.getRating())
                .isActive(p.getIsActive())
                .build();
    }

    private VendorBookingResponse toBookingResponse(KittyPartyVendorBooking b) {
        return VendorBookingResponse.builder()
                .id(b.getId())
                .circleId(b.getCircle().getId())
                .kittyEventId(b.getKittyEvent() != null ? b.getKittyEvent().getId() : null)
                .packageId(b.getVendorPackage().getId())
                .packageName(b.getVendorPackage().getPackageName())
                .communityId(b.getCommunity().getId())
                .bookedByUserId(b.getBookedBy().getId())
                .bookedByName(b.getBookedBy().getFullName())
                .vendorId(b.getVendor() != null ? b.getVendor().getId() : null)
                .guestCount(b.getGuestCount())
                .eventDate(b.getEventDate())
                .baseAmount(b.getBaseAmount())
                .taxAmount(b.getTaxAmount())
                .platformFeeAmount(b.getPlatformFeeAmount())
                .totalAmount(b.getTotalAmount())
                .status(b.getStatus())
                .paymentStatus(b.getPaymentStatus())
                .paymentOrderId(b.getPaymentOrderId())
                .journalEntryId(b.getJournalEntryId())
                .notes(b.getNotes())
                .createdAt(b.getCreatedAt())
                .build();
    }
}
