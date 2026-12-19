package com.manacommunity.api.service.impl;

import com.manacommunity.api.constants.JewelleryTaxonomy;
import com.manacommunity.api.dto.JewelleryDto;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.model.*;
import com.manacommunity.api.repository.*;
import com.manacommunity.api.service.JewelleryService;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.manacommunity.api.media.service.MediaUrlService;

import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional
public class JewelleryServiceImpl implements JewelleryService {

    private final JewelleryVendorProfileRepository vendorRepo;
    private final JewelleryProductRepository productRepo;
    private final JewelleryProductAssetRepository assetRepo;
    private final JewelleryTryOnSessionRepository tryOnRepo;
    private final JewelleryPhotoJobRepository photoJobRepo;
    private final JewelleryWishlistRepository wishlistRepo;
    private final JewelleryAppointmentRepository appointmentRepo;
    private final JewelleryEnquiryRepository enquiryRepo;
    private final MediaUrlService mediaUrlService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private org.springframework.data.redis.core.StringRedisTemplate redisTemplate;

    private static final DateTimeFormatter DT = DateTimeFormatter.ISO_LOCAL_DATE_TIME;

    // ── Vendor ────────────────────────────────────────────────────

    @Override
    public JewelleryDto.VendorResponse registerVendor(AppUser user, JewelleryDto.RegisterVendorRequest req) {
        if (vendorRepo.existsByUser(user)) {
            throw new IllegalStateException("Vendor profile already exists for this user");
        }
        JewelleryVendorProfile vendor = JewelleryVendorProfile.builder()
                .user(user)
                .shopName(req.getShopName())
                .ownerName(req.getOwnerName())
                .phoneNumber(req.getPhoneNumber())
                .email(req.getEmail())
                .address(req.getAddress())
                .openHours(req.getOpenHours())
                .serviceAreas(req.getServiceAreas())
                .specialties(req.getSpecialties())
                .gstNumber(req.getGstNumber())
                .panNumber(req.getPanNumber())
                .bisHallmarkLicense(req.getBisHallmarkLicense())
                .build();
        return toVendorResponse(vendorRepo.save(vendor));
    }

    @Override
    public JewelleryDto.VendorResponse updateMyVendorProfile(AppUser user, JewelleryDto.UpdateVendorProfileRequest req) {
        JewelleryVendorProfile vendor = vendorRepo.findByUser(user)
                .orElseThrow(() -> new ResourceNotFoundException("Vendor profile not found"));
        vendor.setShopName(req.getShopName().trim());
        vendor.setOwnerName(req.getOwnerName().trim());
        vendor.setPhoneNumber(req.getPhoneNumber().trim());
        vendor.setEmail(req.getEmail() != null && !req.getEmail().isBlank() ? req.getEmail().trim() : null);
        vendor.setAddress(req.getAddress().trim());
        vendor.setOpenHours(req.getOpenHours() != null && !req.getOpenHours().isBlank() ? req.getOpenHours().trim() : null);
        vendor.setServiceAreas(req.getServiceAreas() != null && !req.getServiceAreas().isBlank() ? req.getServiceAreas().trim() : null);
        vendor.setSpecialties(req.getSpecialties() != null && !req.getSpecialties().isBlank() ? req.getSpecialties().trim() : null);
        vendor.setGstNumber(req.getGstNumber() != null && !req.getGstNumber().isBlank() ? req.getGstNumber().trim() : null);
        vendor.setPanNumber(req.getPanNumber() != null && !req.getPanNumber().isBlank() ? req.getPanNumber().trim() : null);
        vendor.setBisHallmarkLicense(req.getBisHallmarkLicense() != null && !req.getBisHallmarkLicense().isBlank() ? req.getBisHallmarkLicense().trim() : null);
        if ("REJECTED".equalsIgnoreCase(vendor.getVerificationStatus())) {
            vendor.setVerificationStatus("PENDING");
            vendor.setIsActive(false);
        }
        return toVendorResponse(vendorRepo.save(vendor));
    }

    @Override
    @Transactional(readOnly = true)
    public JewelleryDto.VendorResponse getMyVendorProfile(AppUser user) {
        return vendorRepo.findByUser(user)
                .map(this::toVendorResponse)
                .orElseThrow(() -> new ResourceNotFoundException("Vendor profile not found"));
    }

    @Override
    @Transactional(readOnly = true)
    public List<JewelleryDto.VendorResponse> getNearbyVendors(String area) {
        return vendorRepo.findByIsActiveTrueOrderByRatingDesc()
                .stream()
                .map(this::toVendorResponse)
                .collect(Collectors.toList());
    }

    @Override
    @Transactional(readOnly = true)
    public List<JewelleryDto.VendorResponse> getAllVendors(String verificationStatus) {
        List<JewelleryVendorProfile> vendors = (verificationStatus != null && !verificationStatus.isBlank())
                ? vendorRepo.findByVerificationStatusOrderByCreatedAtDesc(verificationStatus.trim().toUpperCase())
                : vendorRepo.findAllByOrderByCreatedAtDesc();
        return vendors.stream()
                .map(this::toVendorResponse)
                .collect(Collectors.toList());
    }

    @Override
    @Transactional(readOnly = true)
    public JewelleryDto.VendorResponse getVendorById(Long id) {
        return vendorRepo.findByIdAndIsActiveTrue(id)
                .map(this::toVendorResponse)
                .orElseThrow(() -> new ResourceNotFoundException("Vendor not found"));
    }

    @Override
    @Transactional(readOnly = true)
    public List<JewelleryDto.AppointmentResponse> getVendorAppointments(AppUser user) {
        JewelleryVendorProfile vendor = vendorRepo.findByUser(user)
                .orElseThrow(() -> new ResourceNotFoundException("Vendor profile not found"));
        return appointmentRepo.findByVendorOrderByAppointmentDateDescCreatedAtDesc(vendor)
                .stream()
                .map(this::toAppointmentResponse)
                .collect(Collectors.toList());
    }

    private static final java.util.Set<String> VALID_APPOINTMENT_STATUSES =
            java.util.Set.of("PENDING", "CONFIRMED", "COMPLETED", "CANCELLED");

    private static final java.util.Set<String> VALID_PRODUCT_STATUSES =
            java.util.Set.of("ACTIVE", "OUT_OF_STOCK", "DRAFT", "ARCHIVED", "DELETED");

    private static final java.util.Set<String> VALID_PRICE_TYPES =
            java.util.Set.of("FIXED", "ESTIMATED", "ENQUIRY");

    private static final java.util.Set<String> VALID_ENQUIRY_STATUSES =
            java.util.Set.of("OPEN", "RESPONDED", "CLOSED");

    @Override
    public void updateAppointmentStatus(AppUser user, Long appointmentId, String status) {
        JewelleryVendorProfile vendor = vendorRepo.findByUser(user)
                .orElseThrow(() -> new ResourceNotFoundException("Vendor profile not found"));
        JewelleryAppointment appt = appointmentRepo.findByIdAndVendor(appointmentId, vendor)
                .orElseThrow(() -> new ResourceNotFoundException("Appointment not found"));
        if (status == null || status.isBlank()) {
            throw new IllegalArgumentException("Status must not be blank");
        }
        String normalized = status.trim().toUpperCase();
        if (!VALID_APPOINTMENT_STATUSES.contains(normalized)) {
            throw new IllegalArgumentException("Invalid appointment status: " + status);
        }
        appt.setStatus(normalized);
        appointmentRepo.save(appt);
    }

    @Override
    public JewelleryDto.VendorResponse verifyVendor(Long vendorId, boolean verified) {
        JewelleryVendorProfile vendor = vendorRepo.findById(vendorId)
                .orElseThrow(() -> new ResourceNotFoundException("Vendor not found"));
        vendor.setVerificationStatus(verified ? "VERIFIED" : "REJECTED");
        vendor.setVerifiedAt(verified ? java.time.LocalDateTime.now() : null);
        vendor.setIsActive(verified);
        return toVendorResponse(vendorRepo.save(vendor));
    }

    // ── Products ──────────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public Page<JewelleryDto.ProductResponse> getProducts(
            String category, String material, String q, Pageable pageable, AppUser user) {
        return getProducts(category, material, null, null, null, null, null, q, pageable, user);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<JewelleryDto.ProductResponse> getProducts(
            String category,
            String material,
            String purity,
            String occasion,
            String style,
            java.math.BigDecimal maxPrice,
            String sort,
            String q,
            Pageable pageable,
            AppUser user) {
        boolean hasCategory = category != null && !category.isBlank();
        boolean hasMaterial = material != null && !material.isBlank();
        boolean hasPurity = purity != null && !purity.isBlank();
        boolean hasOccasion = occasion != null && !occasion.isBlank();
        boolean hasStyle = style != null && !style.isBlank();
        boolean hasMaxPrice = maxPrice != null && maxPrice.compareTo(java.math.BigDecimal.ZERO) > 0;
        boolean hasSort = sort != null && !sort.isBlank() && !"newest".equalsIgnoreCase(sort.trim());
        boolean hasQuery = q != null && !q.isBlank();

        if (!hasCategory && !hasMaterial && !hasStyle && !hasQuery && !hasPurity && !hasOccasion && !hasMaxPrice && !hasSort) {
            return productRepo.findByStatusAndVendorIsActiveTrueOrderByCreatedAtDesc("ACTIVE", pageable)
                    .map(p -> toProductResponse(p, user));
        }

        String normalizedCategory = hasCategory ? JewelleryTaxonomy.normalizeCategory(category) : null;
        String normalizedMaterial = hasMaterial ? JewelleryTaxonomy.normalizeMaterial(material) : null;
        String normalizedStyle = hasStyle ? JewelleryTaxonomy.normalizeStyleOptional(style) : null;

        List<JewelleryProduct> list;
        if (hasCategory && hasMaterial) {
            list = productRepo.findByCategoryAndMaterialAndStatusOrderByCreatedAtDesc(
                    normalizedCategory, normalizedMaterial, "ACTIVE");
        } else if (hasCategory) {
            list = productRepo.findByCategoryAndStatusOrderByCreatedAtDesc(
                    normalizedCategory, "ACTIVE");
        } else if (hasMaterial) {
            list = productRepo.findByMaterialAndStatusOrderByCreatedAtDesc(
                    normalizedMaterial, "ACTIVE");
        } else if (hasQuery) {
            list = productRepo.searchActive(q.trim(), Pageable.unpaged());
        } else {
            list = productRepo.findByStatusOrderByCreatedAtDesc("ACTIVE", Pageable.unpaged()).getContent();
        }

        list = list.stream()
                .filter(p -> "ACTIVE".equalsIgnoreCase(p.getStatus()))
                .filter(p -> p.getVendor() != null && Boolean.TRUE.equals(p.getVendor().getIsActive()))
                .collect(Collectors.toList());

        if (hasQuery && (hasCategory || hasMaterial)) {
            String queryLower = q.trim().toLowerCase();
            list = list.stream()
                    .filter(p -> (p.getName() != null && p.getName().toLowerCase().contains(queryLower))
                            || (p.getTags() != null && p.getTags().toLowerCase().contains(queryLower))
                            || (p.getDescription() != null && p.getDescription().toLowerCase().contains(queryLower)))
                    .collect(Collectors.toList());
        }

        if (hasPurity) {
            String purityLower = purity.trim().toLowerCase();
            list = list.stream()
                    .filter(p -> p.getPurity() != null && p.getPurity().toLowerCase().contains(purityLower))
                    .collect(Collectors.toList());
        }

        if (hasOccasion) {
            String occLower = occasion.trim().toLowerCase();
            list = list.stream()
                    .filter(p -> (p.getOccasion() != null && p.getOccasion().equalsIgnoreCase(occasion.trim()))
                            || (p.getTags() != null && p.getTags().toLowerCase().contains(occLower)))
                    .collect(Collectors.toList());
        }

        if (normalizedStyle != null) {
            list = list.stream()
                    .filter(p -> p.getStyle() != null && normalizedStyle.equalsIgnoreCase(p.getStyle()))
                    .collect(Collectors.toList());
        }

        if (hasMaxPrice) {
            list = list.stream()
                    .filter(p -> p.getTotalPrice() != null && p.getTotalPrice().compareTo(maxPrice) <= 0)
                    .collect(Collectors.toList());
        }

        if (hasSort) {
            String normalizedSort = sort.trim().toLowerCase();
            list = new java.util.ArrayList<>(list);
            if ("price_asc".equals(normalizedSort)) {
                list.sort(java.util.Comparator.comparing(
                        p -> p.getTotalPrice() != null ? p.getTotalPrice() : java.math.BigDecimal.ZERO));
            } else if ("price_desc".equals(normalizedSort)) {
                list.sort(java.util.Comparator.comparing(
                        (JewelleryProduct p) -> p.getTotalPrice() != null ? p.getTotalPrice() : java.math.BigDecimal.ZERO)
                        .reversed());
            }
        }

        int start = pageable.isPaged() ? (int) pageable.getOffset() : 0;
        int pageSize = pageable.isPaged() ? pageable.getPageSize() : Math.max(list.size(), 1);
        int end = Math.min(start + pageSize, list.size());
        List<JewelleryProduct> pageSlice = start >= list.size() ? List.of() : list.subList(start, end);
        return new org.springframework.data.domain.PageImpl<>(
                pageSlice.stream().map(p -> toProductResponse(p, user)).collect(Collectors.toList()),
                pageable,
                list.size());
    }

    @Override
    @Transactional(readOnly = true)
    public JewelleryDto.CatalogFiltersResponse getCatalogFilters() {
        List<JewelleryProduct> published = productRepo.findPublishedByActiveVendors();
        java.util.Map<String, Long> materialCounts = new java.util.LinkedHashMap<>();
        java.util.Map<String, Long> categoryCounts = new java.util.LinkedHashMap<>();
        java.util.Map<String, Long> styleCounts = new java.util.LinkedHashMap<>();

        long visibleTotal = 0;
        for (JewelleryProduct p : published) {
            if (!"ACTIVE".equalsIgnoreCase(p.getStatus())) continue;
            if (p.getVendor() == null || !Boolean.TRUE.equals(p.getVendor().getIsActive())) continue;
            if (p.getVendor().getVerificationStatus() != null
                    && !"VERIFIED".equalsIgnoreCase(p.getVendor().getVerificationStatus())) {
                continue;
            }
            visibleTotal++;
            if (p.getMaterial() != null && !p.getMaterial().isBlank()) {
                try {
                    String mKey = JewelleryTaxonomy.normalizeMaterial(p.getMaterial());
                    materialCounts.merge(mKey, 1L, Long::sum);
                } catch (IllegalArgumentException ignored) {}
            }
            if (p.getCategory() != null && !p.getCategory().isBlank()) {
                try {
                    String cKey = JewelleryTaxonomy.normalizeCategory(p.getCategory());
                    categoryCounts.merge(cKey, 1L, Long::sum);
                } catch (IllegalArgumentException ignored) {}
            }
            if (p.getStyle() != null && !p.getStyle().isBlank()) {
                try {
                    String sKey = JewelleryTaxonomy.normalizeStyleOptional(p.getStyle());
                    if (sKey != null) styleCounts.merge(sKey, 1L, Long::sum);
                } catch (IllegalArgumentException ignored) {}
            }
        }

        List<JewelleryDto.FilterOption> materials = new java.util.ArrayList<>();
        for (var entry : JewelleryTaxonomy.MATERIAL_LABELS.entrySet()) {
            long count = materialCounts.getOrDefault(entry.getKey(), 0L);
            if (count > 0) {
                materials.add(JewelleryDto.FilterOption.builder()
                        .id(entry.getKey())
                        .name(entry.getValue())
                        .count(count)
                        .build());
            }
        }

        List<JewelleryDto.FilterOption> categories = new java.util.ArrayList<>();
        for (var entry : JewelleryTaxonomy.CATEGORY_LABELS.entrySet()) {
            long count = categoryCounts.getOrDefault(entry.getKey(), 0L);
            if (count > 0) {
                categories.add(JewelleryDto.FilterOption.builder()
                        .id(entry.getKey())
                        .name(entry.getValue())
                        .count(count)
                        .build());
            }
        }

        List<JewelleryDto.FilterOption> styles = new java.util.ArrayList<>();
        for (var entry : JewelleryTaxonomy.STYLE_LABELS.entrySet()) {
            long count = styleCounts.getOrDefault(entry.getKey(), 0L);
            if (count > 0) {
                styles.add(JewelleryDto.FilterOption.builder()
                        .id(entry.getKey())
                        .name(entry.getValue())
                        .count(count)
                        .build());
            }
        }

        return JewelleryDto.CatalogFiltersResponse.builder()
                .totalProducts(visibleTotal)
                .materials(materials)
                .categories(categories)
                .styles(styles)
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public List<JewelleryDto.ProductResponse> getFeaturedProducts(AppUser user) {
        return productRepo.findFeatured(Pageable.ofSize(10))
                .stream()
                .map(p -> toProductResponse(p, user))
                .collect(Collectors.toList());
    }

    @Override
    @Transactional(readOnly = true)
    public JewelleryDto.ProductResponse getProduct(Long id, AppUser user) {
        JewelleryProduct product = productRepo.findByIdAndStatus(id, "ACTIVE")
                .orElseThrow(() -> new ResourceNotFoundException("Product not found"));
        return toProductResponse(product, user);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<JewelleryDto.ProductResponse> getVendorProducts(Long vendorId, Pageable pageable, AppUser user) {
        JewelleryVendorProfile vendor = vendorRepo.findById(vendorId)
                .orElseThrow(() -> new ResourceNotFoundException("Vendor not found"));
        boolean isOwner = user != null && vendor.getUser() != null && vendor.getUser().getId().equals(user.getId());
        boolean isAdmin = user != null && (user.hasRole("SUPER_ADMIN") || user.hasRole("ADMIN") || user.hasRole("MARKETPLACE_ADMIN"));
        if (!Boolean.TRUE.equals(vendor.getIsActive()) && !isOwner && !isAdmin) {
            throw new ResourceNotFoundException("Vendor not found");
        }
        List<JewelleryProduct> list = (isOwner || isAdmin)
                ? productRepo.findByVendorOrderByCreatedAtDesc(vendor).stream()
                        .filter(p -> !"DELETED".equalsIgnoreCase(p.getStatus()))
                        .collect(Collectors.toList())
                : productRepo.findByVendorAndStatusOrderByCreatedAtDesc(vendor, "ACTIVE");
        int start = (int) pageable.getOffset();
        int end   = Math.min(start + pageable.getPageSize(), list.size());
        List<JewelleryProduct> pageSlice = start >= list.size() ? List.of() : list.subList(start, end);
        return new org.springframework.data.domain.PageImpl<>(
                pageSlice.stream().map(p -> toProductResponse(p, user)).collect(Collectors.toList()),
                pageable,
                list.size());
    }

    @Override
    public JewelleryDto.ProductResponse createProduct(AppUser user, JewelleryDto.CreateProductRequest req) {
        JewelleryVendorProfile vendor = vendorRepo.findByUser(user)
                .orElseThrow(() -> new ResourceNotFoundException("Vendor profile not found. Please register as a vendor first."));
        String category = normalizeAndValidateCategory(req.getCategory());
        String material = normalizeAndValidateMaterial(req.getMaterial());
        String style = JewelleryTaxonomy.normalizeStyleOptional(req.getStyle());
        String sku = (req.getSku() != null && !req.getSku().isBlank())
                ? req.getSku().trim()
                : "JWL-" + vendor.getId() + "-" + System.currentTimeMillis();
        String requestedStatus = (req.getStatus() != null && VALID_PRODUCT_STATUSES.contains(req.getStatus().trim().toUpperCase()))
                ? req.getStatus().trim().toUpperCase()
                : "ACTIVE";
        // Unverified vendors can stage DRAFT products, but cannot publish ACTIVE items until verified.
        String status = Boolean.TRUE.equals(vendor.getIsActive()) ? requestedStatus : "DRAFT";
        String priceType = normalizePriceType(req.getPriceType());
        java.math.BigDecimal totalPrice = validateTotalPrice(req.getTotalPrice(), priceType);

        JewelleryProduct product = JewelleryProduct.builder()
                .vendor(vendor)
                .sku(sku)
                .name(req.getName())
                .category(category)
                .material(material)
                .purity(req.getPurity())
                .netWeightG(req.getNetWeightG())
                .description(req.getDescription())
                .huid(req.getHuid())
                .tags(req.getTags())
                .goldRatePerGram(req.getGoldRatePerGram())
                .makingCharges(req.getMakingCharges())
                .stoneCost(req.getStoneCost())
                .totalPrice(totalPrice)
                .priceType(priceType)
                .occasion(req.getOccasion() != null && !req.getOccasion().isBlank() ? req.getOccasion().trim().toUpperCase() : null)
                .style(style)
                .madeToOrder(Boolean.TRUE.equals(req.getMadeToOrder()))
                .gstPercent(req.getGstPercent())
                .stockQuantity(req.getStockQuantity())
                .status(status)
                .stoneDetails(req.getStoneDetails())
                .build();
        JewelleryProduct saved = productRepo.save(product);
        saveProductAssetsAndFit(saved, req, false);
        return toProductResponse(saved, user);
    }

    @Override
    public JewelleryDto.ProductResponse updateProduct(AppUser user, Long productId, JewelleryDto.CreateProductRequest req) {
        JewelleryProduct product = productRepo.findById(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found"));
        boolean isOwner = product.getVendor() != null
                && product.getVendor().getUser() != null
                && product.getVendor().getUser().getId().equals(user.getId());
        boolean isAdmin = user.hasRole("SUPER_ADMIN") || user.hasRole("ADMIN") || user.hasRole("MARKETPLACE_ADMIN");
        if (!isOwner && !isAdmin) {
            throw new IllegalStateException("Not authorized to update this product");
        }

        String category = normalizeAndValidateCategory(req.getCategory());
        String material = normalizeAndValidateMaterial(req.getMaterial());
        String style = JewelleryTaxonomy.normalizeStyleOptional(req.getStyle());
        String priceType = normalizePriceType(req.getPriceType());
        java.math.BigDecimal totalPrice = validateTotalPrice(req.getTotalPrice(), priceType);

        if (req.getSku() != null && !req.getSku().isBlank()) {
            product.setSku(req.getSku().trim());
        }
        product.setName(req.getName().trim());
        product.setCategory(category);
        product.setMaterial(material);
        product.setPurity(req.getPurity());
        product.setNetWeightG(req.getNetWeightG());
        product.setDescription(req.getDescription());
        product.setHuid(req.getHuid());
        product.setTags(req.getTags());
        product.setGoldRatePerGram(req.getGoldRatePerGram());
        product.setMakingCharges(req.getMakingCharges());
        product.setStoneCost(req.getStoneCost());
        product.setTotalPrice(totalPrice);
        product.setPriceType(priceType);
        product.setOccasion(req.getOccasion() != null && !req.getOccasion().isBlank() ? req.getOccasion().trim().toUpperCase() : null);
        product.setStyle(style);
        if (req.getMadeToOrder() != null) {
            product.setMadeToOrder(req.getMadeToOrder());
        }
        product.setGstPercent(req.getGstPercent());
        product.setStockQuantity(req.getStockQuantity());
        if (req.getStoneDetails() != null) {
            product.setStoneDetails(req.getStoneDetails());
        }
        if (req.getStatus() != null && VALID_PRODUCT_STATUSES.contains(req.getStatus().trim().toUpperCase())) {
            String normalizedStatus = req.getStatus().trim().toUpperCase();
            if (!"ACTIVE".equals(normalizedStatus) || isAdmin || (product.getVendor() != null && Boolean.TRUE.equals(product.getVendor().getIsActive()))) {
                product.setStatus(normalizedStatus);
            }
        }

        JewelleryProduct saved = productRepo.save(product);
        saveProductAssetsAndFit(saved, req, true);
        return toProductResponse(saved, user);
    }

    private String normalizeAndValidateCategory(String rawCategory) {
        return JewelleryTaxonomy.normalizeCategory(rawCategory);
    }

    private String normalizeAndValidateMaterial(String rawMaterial) {
        return JewelleryTaxonomy.normalizeMaterial(rawMaterial);
    }

    private String normalizePriceType(String rawPriceType) {
        return (rawPriceType != null && VALID_PRICE_TYPES.contains(rawPriceType.trim().toUpperCase()))
                ? rawPriceType.trim().toUpperCase()
                : "FIXED";
    }

    private java.math.BigDecimal validateTotalPrice(java.math.BigDecimal rawPrice, String priceType) {
        java.math.BigDecimal totalPrice = rawPrice != null ? rawPrice : java.math.BigDecimal.ZERO;
        if (!"ENQUIRY".equals(priceType) && totalPrice.compareTo(java.math.BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Total price must be greater than zero for FIXED or ESTIMATED products");
        }
        return totalPrice;
    }

    private void saveProductAssetsAndFit(
            JewelleryProduct saved, JewelleryDto.CreateProductRequest req, boolean replaceExisting) {
        if (req.getImageUrls() != null) {
            if (replaceExisting) {
                List<JewelleryProductAsset> existingImgs =
                        assetRepo.findByProductAndAssetTypeAndApprovalStatus(saved, "IMAGE_MAIN", "APPROVED");
                if (!existingImgs.isEmpty()) assetRepo.deleteAll(existingImgs);
            }
            for (String url : req.getImageUrls()) {
                if (url != null && !url.isBlank()) {
                    assetRepo.save(JewelleryProductAsset.builder()
                            .product(saved)
                            .assetType("IMAGE_MAIN")
                            .assetUrl(url.trim())
                            .approvalStatus("APPROVED")
                            .build());
                }
            }
        }
        if (req.getTryOnAssetUrl() != null) {
            if (replaceExisting) {
                List<JewelleryProductAsset> existingAr =
                        assetRepo.findByProductAndAssetTypeAndApprovalStatus(saved, "AR_2D", "APPROVED");
                if (!existingAr.isEmpty()) assetRepo.deleteAll(existingAr);
            }
            if (!req.getTryOnAssetUrl().isBlank()) {
                assetRepo.save(JewelleryProductAsset.builder()
                        .product(saved)
                        .assetType("AR_2D")
                        .assetUrl(req.getTryOnAssetUrl().trim())
                        .approvalStatus("APPROVED")
                        .build());
            }
        }

        if (jdbcTemplate != null
                && (req.getDropLengthMm() != null || req.getSizeMm() != null || req.getNecklaceLengthIn() != null)) {
            jdbcTemplate.update("""
                    INSERT INTO product_fit_attributes (product_id, drop_length_mm, size_mm, necklace_length_in)
                    VALUES (?, ?, ?, ?)
                    ON CONFLICT (product_id) DO UPDATE SET
                        drop_length_mm = EXCLUDED.drop_length_mm,
                        size_mm = EXCLUDED.size_mm,
                        necklace_length_in = EXCLUDED.necklace_length_in
                    """,
                    saved.getId(), req.getDropLengthMm(), req.getSizeMm(), req.getNecklaceLengthIn());
        }
    }

    @Override
    public JewelleryDto.ProductResponse updateProductStatus(AppUser user, Long productId, String status) {
        if (status == null || status.isBlank()) {
            throw new IllegalArgumentException("Status must not be blank");
        }
        String normalized = status.trim().toUpperCase();
        if (!VALID_PRODUCT_STATUSES.contains(normalized)) {
            throw new IllegalArgumentException("Invalid product status: " + status);
        }
        JewelleryProduct product = productRepo.findById(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found"));
        boolean isOwner = product.getVendor() != null
                && product.getVendor().getUser() != null
                && product.getVendor().getUser().getId().equals(user.getId());
        boolean isAdmin = user.hasRole("SUPER_ADMIN") || user.hasRole("ADMIN") || user.hasRole("MARKETPLACE_ADMIN");
        if (!isOwner && !isAdmin) {
            throw new IllegalStateException("Not authorized to update this product");
        }
        if ("ACTIVE".equals(normalized) && !isAdmin && (product.getVendor() == null || !Boolean.TRUE.equals(product.getVendor().getIsActive()))) {
            throw new IllegalStateException("Vendor profile must be verified before publishing active products");
        }
        product.setStatus(normalized);
        return toProductResponse(productRepo.save(product), user);
    }

    @Override
    public void deleteProduct(AppUser user, Long productId) {
        JewelleryProduct product = productRepo.findById(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found"));
        boolean isOwner = product.getVendor() != null
                && product.getVendor().getUser() != null
                && product.getVendor().getUser().getId().equals(user.getId());
        boolean isAdmin = user.hasRole("SUPER_ADMIN") || user.hasRole("ADMIN") || user.hasRole("MARKETPLACE_ADMIN");
        if (!isOwner && !isAdmin) {
            throw new IllegalStateException("Not authorized to delete this product");
        }
        product.setStatus("DELETED");
        productRepo.save(product);
    }

    // ── Try-On ────────────────────────────────────────────────────

    @Override
    public JewelleryDto.TryOnSessionResponse startTryOnSession(AppUser user, JewelleryDto.StartTryOnRequest req) {
        JewelleryProduct product = productRepo.findById(req.getProductId())
                .orElseThrow(() -> new ResourceNotFoundException("Product not found"));
        JewelleryTryOnSession session = JewelleryTryOnSession.builder()
                .user(user)
                .product(product)
                .mode(req.getMode())
                .platform(req.getPlatform())
                .provider("PHOTO".equals(req.getMode()) ? "INTERNAL" : "MIRRAR")
                .build();
        session = tryOnRepo.save(session);
        return JewelleryDto.TryOnSessionResponse.builder()
                .id(session.getId())
                .productId(product.getId())
                .provider(session.getProvider())
                .mode(session.getMode())
                .platform(session.getPlatform())
                .status(session.getStatus())
                .startedAt(session.getStartedAt().format(DT))
                .build();
    }

    @Override
    public JewelleryDto.PhotoJobResponse submitPhotoJob(AppUser user, Long sessionId, String sourceS3Key) {
        if (sourceS3Key == null || sourceS3Key.isBlank()) {
            throw new IllegalArgumentException("sourceS3Key must not be blank");
        }
        JewelleryTryOnSession session = tryOnRepo.findById(sessionId)
                .orElseThrow(() -> new ResourceNotFoundException("Try-on session not found"));
        if (session.getUser() == null || !session.getUser().getId().equals(user.getId())) {
            throw new IllegalStateException("Not authorized to submit photo job for this session");
        }
        JewelleryPhotoJob job = JewelleryPhotoJob.builder()
                .user(user)
                .product(session.getProduct())
                .provider("INTERNAL")
                .sourceObjectKey(sourceS3Key.trim())
                .build();
        job = photoJobRepo.save(job);
        if (redisTemplate != null) {
            try {
                redisTemplate.opsForList().leftPush("queue:jewellery:jobs", String.valueOf(job.getId()));
            } catch (Exception e) {
                // Non-fatal, worker will sweep DB fallback
            }
        }
        return toPhotoJobResponse(job);
    }

    @Override
    @Transactional(readOnly = true)
    public JewelleryDto.PhotoJobResponse getPhotoJobStatus(AppUser user, Long jobId) {
        JewelleryPhotoJob job = photoJobRepo.findByIdAndUser(jobId, user)
                .orElseThrow(() -> new ResourceNotFoundException("Photo job not found"));
        return toPhotoJobResponse(job);
    }

    @Override
    public void deletePhoto(AppUser user, Long jobId) {
        JewelleryPhotoJob job = photoJobRepo.findByIdAndUser(jobId, user)
                .orElseThrow(() -> new ResourceNotFoundException("Photo job not found"));
        job.setStatus("DELETION_PENDING");
        photoJobRepo.save(job);
    }

    // ── Wishlist ──────────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public List<JewelleryDto.WishlistItemResponse> getWishlist(AppUser user) {
        return wishlistRepo.findByUserOrderBySavedAtDesc(user)
                .stream()
                .map(w -> JewelleryDto.WishlistItemResponse.builder()
                        .id(w.getId())
                        .productId(w.getProduct().getId())
                        .product(toProductResponse(w.getProduct(), user))
                        .savedAt(w.getSavedAt().format(DT))
                        .build())
                .collect(Collectors.toList());
    }

    @Override
    public JewelleryDto.WishlistItemResponse addToWishlist(AppUser user, Long productId) {
        JewelleryProduct product = productRepo.findById(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found"));
        java.util.Optional<JewelleryWishlist> existing = wishlistRepo.findByUserAndProduct(user, product);
        if (existing.isPresent()) {
            JewelleryWishlist item = existing.get();
            return JewelleryDto.WishlistItemResponse.builder()
                    .id(item.getId())
                    .productId(productId)
                    .product(toProductResponse(product, user))
                    .savedAt(item.getSavedAt().format(DT))
                    .build();
        }
        JewelleryWishlist item = JewelleryWishlist.builder()
                .user(user)
                .product(product)
                .build();
        item = wishlistRepo.save(item);
        return JewelleryDto.WishlistItemResponse.builder()
                .id(item.getId())
                .productId(productId)
                .product(toProductResponse(product, user))
                .savedAt(item.getSavedAt().format(DT))
                .build();
    }

    @Override
    public void removeFromWishlist(AppUser user, Long productId) {
        JewelleryProduct product = productRepo.findById(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found"));
        wishlistRepo.deleteByUserAndProduct(user, product);
    }

    // ── Appointments ──────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public List<JewelleryDto.AppointmentResponse> getMyAppointments(AppUser user) {
        return appointmentRepo.findByUserOrderByAppointmentDateDescCreatedAtDesc(user)
                .stream()
                .map(this::toAppointmentResponse)
                .collect(Collectors.toList());
    }

    @Override
    public JewelleryDto.AppointmentResponse bookAppointment(AppUser user, JewelleryDto.CreateAppointmentRequest req) {
        if (req.getDate().isBefore(java.time.LocalDate.now())) {
            throw new IllegalArgumentException("Appointment date cannot be in the past");
        }
        JewelleryVendorProfile vendor = vendorRepo.findByIdAndIsActiveTrue(req.getVendorId())
                .orElseThrow(() -> new ResourceNotFoundException("Vendor not found"));

        String normalizedTime = req.getTime().trim();
        List<JewelleryAppointment> booked = appointmentRepo.findByVendorAndAppointmentDateAndStatusIn(
                vendor, req.getDate(), List.of("PENDING", "CONFIRMED"));
        boolean slotTaken = booked != null && booked.stream()
                .anyMatch(a -> a.getAppointmentTime() != null && a.getAppointmentTime().trim().equalsIgnoreCase(normalizedTime));
        if (slotTaken) {
            throw new IllegalStateException("Selected time slot is already booked");
        }

        JewelleryAppointment appt = JewelleryAppointment.builder()
                .user(user)
                .vendor(vendor)
                .appointmentDate(req.getDate())
                .appointmentTime(normalizedTime)
                .purpose(req.getPurpose().trim().toUpperCase())
                .notes(req.getNotes())
                .build();
        return toAppointmentResponse(appointmentRepo.save(appt));
    }

    @Override
    public void cancelAppointment(AppUser user, Long appointmentId, String reason) {
        JewelleryAppointment appt = appointmentRepo.findByIdAndUser(appointmentId, user)
                .orElseThrow(() -> new ResourceNotFoundException("Appointment not found"));
        if ("COMPLETED".equalsIgnoreCase(appt.getStatus())) {
            throw new IllegalStateException("Cannot cancel an already completed appointment");
        }
        appt.setStatus("CANCELLED");
        appt.setCancellationReason(reason);
        appointmentRepo.save(appt);
    }

    private static final List<String> ALL_SLOTS = List.of(
            "10:00 AM", "11:00 AM", "12:00 PM",
            "02:00 PM", "03:00 PM", "04:00 PM", "05:00 PM"
    );

    @Override
    @Transactional(readOnly = true)
    public List<String> getAvailableSlots(Long vendorId, java.time.LocalDate date) {
        JewelleryVendorProfile vendor = vendorRepo.findByIdAndIsActiveTrue(vendorId)
                .orElseThrow(() -> new ResourceNotFoundException("Vendor not found"));

        List<JewelleryAppointment> booked = appointmentRepo.findByVendorAndAppointmentDateAndStatusIn(
                vendor, date, List.of("PENDING", "CONFIRMED"));

        java.util.Set<String> bookedTimes = booked.stream()
                .map(JewelleryAppointment::getAppointmentTime)
                .map(String::trim)
                .collect(Collectors.toSet());

        return ALL_SLOTS.stream()
                .filter(slot -> !bookedTimes.contains(slot))
                .collect(Collectors.toList());
    }

    // ── Mappers ───────────────────────────────────────────────────

    private JewelleryDto.VendorResponse toVendorResponse(JewelleryVendorProfile v) {
        return JewelleryDto.VendorResponse.builder()
                .id(v.getId())
                .shopName(v.getShopName())
                .ownerName(v.getOwnerName())
                .phoneNumber(v.getPhoneNumber())
                .address(v.getAddress())
                .serviceAreas(v.getServiceAreas())
                .specialties(v.getSpecialties())
                .imageUrl(v.getImageUrl())
                .rating(v.getRating())
                .reviewCount(v.getReviewCount())
                .openHours(v.getOpenHours())
                .isVerified("VERIFIED".equals(v.getVerificationStatus()))
                .verificationStatus(v.getVerificationStatus())
                .bisHallmarkLicense(v.getBisHallmarkLicense())
                .gstNumber(v.getGstNumber())
                .email(v.getEmail())
                .build();
    }

    private JewelleryDto.ProductResponse toProductResponse(JewelleryProduct p, AppUser user) {
        List<String> imageUrls = assetRepo
                .findByProductAndAssetTypeAndApprovalStatus(p, "IMAGE_MAIN", "APPROVED")
                .stream()
                .map(JewelleryProductAsset::getAssetUrl)
                .collect(Collectors.toList());

        String tryOnAssetUrl = assetRepo
                .findByProductAndAssetTypeAndApprovalStatus(p, "AR_2D", "APPROVED")
                .stream()
                .findFirst()
                .map(JewelleryProductAsset::getAssetUrl)
                .orElse(null);

        boolean wishlisted = user != null && wishlistRepo.existsByUserAndProduct(user, p);

        List<String> tagList = (p.getTags() != null && !p.getTags().isBlank())
                ? java.util.Arrays.stream(p.getTags().split(","))
                        .map(String::trim)
                        .filter(s -> !s.isEmpty())
                        .collect(Collectors.toList())
                : null;

        return JewelleryDto.ProductResponse.builder()
                .id(p.getId())
                .vendorId(p.getVendor().getId())
                .vendorName(p.getVendor().getShopName())
                .sku(p.getSku())
                .name(p.getName())
                .category(p.getCategory())
                .material(p.getMaterial())
                .purity(p.getPurity())
                .netWeightG(p.getNetWeightG())
                .description(p.getDescription())
                .huid(p.getHuid())
                .imageUrls(imageUrls)
                .tryOnAssetUrl(tryOnAssetUrl)
                .goldRatePerGram(p.getGoldRatePerGram())
                .makingCharges(p.getMakingCharges())
                .stoneCost(p.getStoneCost())
                .totalPrice(p.getTotalPrice())
                .priceType(p.getPriceType() != null ? p.getPriceType() : "FIXED")
                .occasion(p.getOccasion())
                .style(p.getStyle())
                .madeToOrder(Boolean.TRUE.equals(p.getMadeToOrder()))
                .gstPercent(p.getGstPercent())
                .stockQuantity(p.getStockQuantity())
                .status(p.getStatus())
                .isWishlisted(wishlisted)
                .tags(tagList)
                .stoneDetails(p.getStoneDetails())
                .build();
    }

    private JewelleryDto.PhotoJobResponse toPhotoJobResponse(JewelleryPhotoJob j) {
        String outputUrl = null;
        if (j.getOutputObjectKey() != null && !j.getOutputObjectKey().isBlank()) {
            outputUrl = j.getOutputObjectKey().startsWith("http")
                    ? j.getOutputObjectKey()
                    : mediaUrlService.resolveStoredUrl(j.getOutputObjectKey());
        }
        return JewelleryDto.PhotoJobResponse.builder()
                .id(j.getId())
                .status(j.getStatus())
                .outputUrl(outputUrl)
                .createdAt(j.getCreatedAt().format(DT))
                .completedAt(j.getCompletedAt() != null ? j.getCompletedAt().format(DT) : null)
                .errorCode(j.getErrorCode())
                .build();
    }

    private JewelleryDto.AppointmentResponse toAppointmentResponse(JewelleryAppointment a) {
        AppUser customer = a.getUser();
        return JewelleryDto.AppointmentResponse.builder()
                .id(a.getId())
                .vendorId(a.getVendor().getId())
                .vendorName(a.getVendor().getShopName())
                .shopAddress(a.getVendor().getAddress())
                .customerId(customer != null ? customer.getId() : null)
                .customerName(customer != null ? customer.getFullName() : null)
                .customerPhone(customer != null ? customer.getPhone() : null)
                .date(a.getAppointmentDate().toString())
                .time(a.getAppointmentTime())
                .purpose(a.getPurpose())
                .notes(a.getNotes())
                .status(a.getStatus())
                .build();
    }

    // ── Enquiries ─────────────────────────────────────────────────

    @Override
    public JewelleryDto.EnquiryResponse createEnquiry(AppUser user, JewelleryDto.CreateEnquiryRequest req) {
        JewelleryProduct product = productRepo.findByIdAndStatus(req.getProductId(), "ACTIVE")
                .orElseThrow(() -> new ResourceNotFoundException("Product not found"));
        String customerName = (req.getCustomerName() != null && !req.getCustomerName().isBlank())
                ? req.getCustomerName().trim()
                : (user.getFullName() != null && !user.getFullName().isBlank() ? user.getFullName() : user.getEmail());
        String customerPhone = (req.getCustomerPhone() != null && !req.getCustomerPhone().isBlank())
                ? req.getCustomerPhone().trim()
                : user.getPhone();
        String channel = (req.getPreferredChannel() != null && !req.getPreferredChannel().isBlank())
                ? req.getPreferredChannel().trim().toUpperCase()
                : "WHATSAPP";
        String ref = "JWL-ENQ-" + Long.toString(System.currentTimeMillis(), 36).toUpperCase();

        JewelleryEnquiry enquiry = JewelleryEnquiry.builder()
                .enquiryRef(ref)
                .user(user)
                .product(product)
                .vendor(product.getVendor())
                .customerName(customerName != null ? customerName : "Community Resident")
                .customerPhone(customerPhone)
                .message(req.getMessage() != null ? req.getMessage().trim() : null)
                .preferredChannel(channel)
                .build();
        return toEnquiryResponse(enquiryRepo.save(enquiry));
    }

    @Override
    @Transactional(readOnly = true)
    public List<JewelleryDto.EnquiryResponse> getMyEnquiries(AppUser user) {
        return enquiryRepo.findByUserOrderByCreatedAtDesc(user)
                .stream()
                .map(this::toEnquiryResponse)
                .collect(Collectors.toList());
    }

    @Override
    @Transactional(readOnly = true)
    public List<JewelleryDto.EnquiryResponse> getVendorEnquiries(AppUser user) {
        JewelleryVendorProfile vendor = vendorRepo.findByUser(user)
                .orElseThrow(() -> new ResourceNotFoundException("Vendor profile not found"));
        return enquiryRepo.findByVendorOrderByCreatedAtDesc(vendor)
                .stream()
                .map(this::toEnquiryResponse)
                .collect(Collectors.toList());
    }

    @Override
    public void updateEnquiryStatus(AppUser user, Long enquiryId, String status) {
        JewelleryVendorProfile vendor = vendorRepo.findByUser(user)
                .orElseThrow(() -> new ResourceNotFoundException("Vendor profile not found"));
        JewelleryEnquiry enquiry = enquiryRepo.findByIdAndVendor(enquiryId, vendor)
                .orElseThrow(() -> new ResourceNotFoundException("Enquiry not found"));
        if (status == null || status.isBlank()) {
            throw new IllegalArgumentException("Status must not be blank");
        }
        String normalized = status.trim().toUpperCase();
        if (!VALID_ENQUIRY_STATUSES.contains(normalized)) {
            throw new IllegalArgumentException("Invalid enquiry status: " + status);
        }
        enquiry.setStatus(normalized);
        enquiryRepo.save(enquiry);
    }

    private JewelleryDto.EnquiryResponse toEnquiryResponse(JewelleryEnquiry e) {
        return JewelleryDto.EnquiryResponse.builder()
                .id(e.getId())
                .enquiryRef(e.getEnquiryRef())
                .productId(e.getProduct().getId())
                .productName(e.getProduct().getName())
                .productSku(e.getProduct().getSku())
                .vendorId(e.getVendor().getId())
                .vendorName(e.getVendor().getShopName())
                .vendorPhone(e.getVendor().getPhoneNumber())
                .customerName(e.getCustomerName())
                .customerPhone(e.getCustomerPhone())
                .message(e.getMessage())
                .preferredChannel(e.getPreferredChannel())
                .status(e.getStatus())
                .createdAt(e.getCreatedAt() != null ? e.getCreatedAt().format(DT) : null)
                .build();
    }
}
