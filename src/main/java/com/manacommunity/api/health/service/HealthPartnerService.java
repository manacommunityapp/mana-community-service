package com.manacommunity.api.health.service;

import com.manacommunity.api.health.dto.HealthPartnerDtos.*;
import com.manacommunity.api.health.entity.HealthHomecareBooking;
import com.manacommunity.api.health.entity.HealthLabHomeCollection;
import com.manacommunity.api.health.entity.HealthLabPackage;
import com.manacommunity.api.health.entity.HealthProvider;
import com.manacommunity.api.health.enums.HealthEnums.LabCollectionStatus;
import com.manacommunity.api.health.enums.HealthEnums.ProviderCategory;
import com.manacommunity.api.health.repository.HealthHomecareBookingRepository;
import com.manacommunity.api.health.repository.HealthLabHomeCollectionRepository;
import com.manacommunity.api.health.repository.HealthLabPackageRepository;
import com.manacommunity.api.health.repository.HealthProviderRepository;
import com.manacommunity.api.notification.AppPush;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/**
 * Society admins register, verify, and link local lab and home-care partners;
 * residents book them once active; partners fulfil bookings from the Partner app.
 */
@Service
@RequiredArgsConstructor
@Transactional
public class HealthPartnerService {

    private static final List<ProviderCategory> PARTNER_CATEGORIES =
            List.of(ProviderCategory.DIAGNOSTIC_CENTER, ProviderCategory.HOME_CARE);

    private static final Set<String> VALID_HOMECARE_ROLES = Set.of(
            "Nurse", "Physiotherapist", "Attendant", "Elder Care", "Post-Surgery Care", "Medical Equipment"
    );

    private final HealthProviderRepository providers;
    private final HealthLabPackageRepository labPackages;
    private final HealthLabHomeCollectionRepository labCollections;
    private final HealthHomecareBookingRepository homecareBookings;
    private final AppUserRepository users;
    private final AppPush push;

    // ── Society Admin ─────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<HealthPartnerAdminView> getPartnersForAdmin(Long communityId) {
        return providers.findByTenantIdAndCategoryInAndIsActiveTrueOrderByIdDesc(communityId, PARTNER_CATEGORIES)
                .stream()
                .map(this::toAdminView)
                .toList();
    }

    public HealthPartnerAdminView addPartner(Long communityId, AddPartnerRequest req) {
        if (!PARTNER_CATEGORIES.contains(req.category())) {
            throw new IllegalArgumentException("Partner type must be DIAGNOSTIC_CENTER or HOME_CARE.");
        }
        String serviceRole = null;
        if (req.category() == ProviderCategory.HOME_CARE) {
            serviceRole = req.serviceRole() != null && VALID_HOMECARE_ROLES.contains(req.serviceRole().trim())
                    ? req.serviceRole().trim()
                    : "Nurse";
        }
        HealthProvider saved = providers.save(HealthProvider.builder()
                .tenantId(communityId)
                .category(req.category())
                .name(req.name().trim())
                .primaryPhone(req.phone().trim())
                .officialEmail(trimToNull(req.email()))
                .address(trimToNull(req.address()))
                .bioSummary(trimToNull(req.bioSummary()))
                .serviceRole(serviceRole)
                .hourlyRate(req.category() == ProviderCategory.HOME_CARE ? defaultRate(req.hourlyRate(), 300) : null)
                .dailyRate(req.category() == ProviderCategory.HOME_CARE ? defaultRate(req.dailyRate(), 1200) : null)
                .isVerified(false)
                .isActive(true)
                .build());
        return toAdminView(saved);
    }

    public HealthPartnerAdminView setVerified(Long communityId, Long partnerId, boolean verified) {
        HealthProvider provider = partnerIn(communityId, partnerId);
        provider.setIsVerified(verified);
        return toAdminView(providers.save(provider));
    }

    public HealthPartnerAdminView linkAccount(Long communityId, Long partnerId, String phone) {
        HealthProvider provider = partnerIn(communityId, partnerId);
        if (phone == null || phone.isBlank()) {
            provider.setAppUserId(null);
        } else {
            AppUser user = users.findByPhone(phone.trim())
                    .filter(u -> u.getCommunity() != null && communityId.equals(u.getCommunity().getId()))
                    .orElseThrow(() -> new IllegalArgumentException("Nobody in this society has an account with that phone number."));
            provider.setAppUserId(user.getId());
        }
        return toAdminView(providers.save(provider));
    }

    // ── Resident Catalog & Booking ────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<LabPackageView> getVerifiedLabPackages(Long communityId) {
        List<HealthProvider> labs = providers.findByTenantIdAndCategoryAndIsActiveTrueAndIsVerifiedTrue(
                communityId, ProviderCategory.DIAGNOSTIC_CENTER);
        if (labs.isEmpty()) {
            return List.of();
        }
        Map<Long, String> labNames = new HashMap<>();
        List<Long> ids = new ArrayList<>();
        for (HealthProvider lab : labs) {
            labNames.put(lab.getId(), lab.getName());
            ids.add(lab.getId());
        }
        return labPackages.findByTenantIdAndProviderIdInAndIsActiveTrueOrderByIdDesc(communityId, ids).stream()
                .map(pkg -> toPackageView(pkg, labNames.get(pkg.getProviderId())))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<HomecareProviderView> getVerifiedHomecareProviders(Long communityId) {
        return providers.findByTenantIdAndCategoryAndIsActiveTrueAndIsVerifiedTrue(
                        communityId, ProviderCategory.HOME_CARE).stream()
                .map(this::toHomecareProviderView)
                .toList();
    }

    public HomecareBookingView bookHomecare(Long communityId, Long residentUserId, BookHomecareRequest req) {
        long providerId;
        try {
            providerId = Long.parseLong(req.providerId().trim());
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Choose a valid home-care partner.");
        }
        HealthProvider provider = providers.findById(providerId)
                .filter(p -> communityId.equals(p.getTenantId())
                        && p.getCategory() == ProviderCategory.HOME_CARE
                        && Boolean.TRUE.equals(p.getIsActive())
                        && Boolean.TRUE.equals(p.getIsVerified()))
                .orElseThrow(() -> new IllegalArgumentException("Home-care partner not found or not verified yet."));

        int daily = defaultRate(provider.getDailyRate(), 1200);
        int hourly = defaultRate(provider.getHourlyRate(), 300);
        String shift = req.shiftType().trim();
        int fee = shift.toLowerCase(Locale.ROOT).contains("visit") || shift.toLowerCase(Locale.ROOT).contains("hourly")
                ? hourly
                : daily;

        HealthHomecareBooking saved = homecareBookings.save(HealthHomecareBooking.builder()
                .tenantId(communityId)
                .providerId(provider.getId())
                .residentUserId(residentUserId)
                .patientName(req.patientName().trim())
                .serviceType(req.serviceType().trim())
                .shiftType(shift)
                .serviceDate(req.serviceDate().trim())
                .startTime(req.startTime().trim())
                .address(req.address().trim())
                .notes(trimToNull(req.notes()))
                .fee(fee)
                .status("BOOKED")
                .build());

        if (provider.getAppUserId() != null) {
            push.send(provider.getAppUserId(), "partner", "New home-care booking",
                    saved.getServiceType() + " · " + saved.getAddress(),
                    Map.of("type", "HEALTH_HOMECARE_BOOKING", "bookingId", saved.getBookingUuid().toString()));
        }
        return toHomecareBookingView(saved, provider.getName());
    }

    @Transactional(readOnly = true)
    public List<HomecareBookingView> getMyHomecareBookings(Long communityId, Long residentUserId) {
        List<HealthHomecareBooking> rows = homecareBookings.findByTenantIdAndResidentUserIdOrderByCreatedAtDesc(
                communityId, residentUserId);
        Map<Long, String> names = providerNames(rows.stream().map(HealthHomecareBooking::getProviderId).toList());
        return rows.stream().map(b -> toHomecareBookingView(b, names.get(b.getProviderId()))).toList();
    }

    // ── Partner App ───────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<HealthPartnerAdminView> getMyPartnerProfiles(Long communityId, Long partnerUserId) {
        return partnerProvidersForUser(communityId, partnerUserId, null).stream()
                .map(this::toAdminView)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<PartnerLabBookingView> getPartnerLabBookings(Long communityId, Long partnerUserId) {
        List<Long> providerIds = partnerProvidersForUser(communityId, partnerUserId, ProviderCategory.DIAGNOSTIC_CENTER)
                .stream().map(HealthProvider::getId).toList();
        if (providerIds.isEmpty()) {
            return List.of();
        }
        return labCollections.findByTenantIdAndProviderIdInOrderByCreatedAtDesc(communityId, providerIds).stream()
                .map(this::toPartnerLabBookingView)
                .toList();
    }

    public PartnerLabBookingView assignLabCollector(
            Long communityId, Long partnerUserId, UUID bookingUuid, AssignCollectorRequest req) {
        HealthLabHomeCollection booking = ownedLabBooking(communityId, partnerUserId, bookingUuid);
        if (booking.getStatus() == LabCollectionStatus.REPORT_READY || booking.getStatus() == LabCollectionStatus.CANCELLED) {
            throw new IllegalStateException("This lab booking is already " + booking.getStatus().name().toLowerCase(Locale.ROOT).replace('_', ' ') + ".");
        }
        booking.setPhlebotomistName(req.collectorName().trim());
        booking.setPhlebotomistPhone(trimToNull(req.collectorPhone()));
        if (booking.getStatus() == LabCollectionStatus.BOOKED) {
            booking.setStatus(LabCollectionStatus.PHLEBOTOMIST_ASSIGNED);
        }
        HealthLabHomeCollection saved = labCollections.save(booking);
        push.send(saved.getResidentUserId(), "community", "Phlebotomist assigned",
                saved.getPhlebotomistName() + " assigned for " + saved.getPackageName(),
                Map.of("type", "HEALTH_LAB_BOOKING", "bookingId", saved.getBookingUuid().toString()));
        return toPartnerLabBookingView(saved);
    }

    public PartnerLabBookingView updateLabStatus(
            Long communityId, Long partnerUserId, UUID bookingUuid, UpdateLabStatusRequest req) {
        HealthLabHomeCollection booking = ownedLabBooking(communityId, partnerUserId, bookingUuid);
        LabCollectionStatus current = booking.getStatus();
        LabCollectionStatus next = req.status();
        boolean allowed = switch (next) {
            case SAMPLE_COLLECTED -> current == LabCollectionStatus.BOOKED || current == LabCollectionStatus.PHLEBOTOMIST_ASSIGNED;
            case PROCESSING -> current == LabCollectionStatus.SAMPLE_COLLECTED;
            case REPORT_READY -> current == LabCollectionStatus.PHLEBOTOMIST_ASSIGNED
                    || current == LabCollectionStatus.SAMPLE_COLLECTED
                    || current == LabCollectionStatus.PROCESSING;
            case CANCELLED -> current != LabCollectionStatus.REPORT_READY && current != LabCollectionStatus.CANCELLED;
            default -> false;
        };
        if (!allowed) {
            throw new IllegalStateException("Cannot change lab booking from " + current + " to " + next + ".");
        }
        String reportUrl = trimToNull(req.reportUrl());
        if (next == LabCollectionStatus.REPORT_READY && reportUrl == null && trimToNull(booking.getReportUrl()) == null) {
            throw new IllegalArgumentException("Enter the report link before marking the report ready.");
        }
        if (reportUrl != null) {
            booking.setReportUrl(reportUrl);
        }
        booking.setStatus(next);
        HealthLabHomeCollection saved = labCollections.save(booking);
        String title = next == LabCollectionStatus.REPORT_READY ? "Lab report ready"
                : next == LabCollectionStatus.CANCELLED ? "Lab booking cancelled"
                : "Lab booking updated";
        push.send(saved.getResidentUserId(), "community", title,
                saved.getPackageName() + " · " + next.name().toLowerCase(Locale.ROOT).replace('_', ' '),
                Map.of("type", "HEALTH_LAB_BOOKING", "bookingId", saved.getBookingUuid().toString()));
        return toPartnerLabBookingView(saved);
    }

    @Transactional(readOnly = true)
    public List<HomecareBookingView> getPartnerHomecareBookings(Long communityId, Long partnerUserId) {
        List<HealthProvider> myCare = partnerProvidersForUser(communityId, partnerUserId, ProviderCategory.HOME_CARE);
        if (myCare.isEmpty()) {
            return List.of();
        }
        Map<Long, String> names = new HashMap<>();
        List<Long> ids = new ArrayList<>();
        for (HealthProvider p : myCare) {
            names.put(p.getId(), p.getName());
            ids.add(p.getId());
        }
        return homecareBookings.findByTenantIdAndProviderIdInOrderByCreatedAtDesc(communityId, ids).stream()
                .map(b -> toHomecareBookingView(b, names.get(b.getProviderId())))
                .toList();
    }

    public HomecareBookingView assignHomecareCaregiver(
            Long communityId, Long partnerUserId, UUID bookingUuid, AssignCaregiverRequest req) {
        HealthHomecareBooking booking = ownedHomecareBooking(communityId, partnerUserId, bookingUuid);
        if ("COMPLETED".equals(booking.getStatus()) || "CANCELLED".equals(booking.getStatus())) {
            throw new IllegalStateException("This home-care booking is already " + booking.getStatus().toLowerCase(Locale.ROOT) + ".");
        }
        booking.setCaregiverName(req.caregiverName().trim());
        booking.setCaregiverPhone(trimToNull(req.caregiverPhone()));
        if ("BOOKED".equals(booking.getStatus())) {
            booking.setStatus("CAREGIVER_ASSIGNED");
        }
        HealthHomecareBooking saved = homecareBookings.save(booking);
        push.send(saved.getResidentUserId(), "community", "Caregiver assigned",
                saved.getCaregiverName() + " will attend " + saved.getServiceType(),
                Map.of("type", "HEALTH_HOMECARE_BOOKING", "bookingId", saved.getBookingUuid().toString()));
        return toHomecareBookingView(saved, null);
    }

    public HomecareBookingView updateHomecareStatus(
            Long communityId, Long partnerUserId, UUID bookingUuid, UpdateHomecareStatusRequest req) {
        HealthHomecareBooking booking = ownedHomecareBooking(communityId, partnerUserId, bookingUuid);
        String current = booking.getStatus();
        String next = req.status().trim().toUpperCase(Locale.ROOT);
        boolean allowed = switch (next) {
            case "IN_PROGRESS" -> "BOOKED".equals(current) || "CAREGIVER_ASSIGNED".equals(current);
            case "COMPLETED" -> "CAREGIVER_ASSIGNED".equals(current) || "IN_PROGRESS".equals(current);
            case "CANCELLED" -> !"COMPLETED".equals(current) && !"CANCELLED".equals(current);
            default -> false;
        };
        if (!allowed) {
            throw new IllegalStateException("Cannot change home-care booking from " + current + " to " + next + ".");
        }
        booking.setStatus(next);
        HealthHomecareBooking saved = homecareBookings.save(booking);
        push.send(saved.getResidentUserId(), "community", "Home-care status updated",
                saved.getServiceType() + " · " + next.toLowerCase(Locale.ROOT).replace('_', ' '),
                Map.of("type", "HEALTH_HOMECARE_BOOKING", "bookingId", saved.getBookingUuid().toString()));
        return toHomecareBookingView(saved, null);
    }

    @Transactional(readOnly = true)
    public List<LabPackageView> getPartnerPackages(Long communityId, Long partnerUserId) {
        List<HealthProvider> labs = partnerProvidersForUser(communityId, partnerUserId, ProviderCategory.DIAGNOSTIC_CENTER);
        if (labs.isEmpty()) {
            return List.of();
        }
        Map<Long, String> names = new HashMap<>();
        List<Long> ids = new ArrayList<>();
        for (HealthProvider lab : labs) {
            names.put(lab.getId(), lab.getName());
            ids.add(lab.getId());
        }
        return labPackages.findByTenantIdAndProviderIdInOrderByIdDesc(communityId, ids).stream()
                .map(pkg -> toPackageView(pkg, names.get(pkg.getProviderId())))
                .toList();
    }

    public LabPackageView createPartnerPackage(Long communityId, Long partnerUserId, CreateLabPackageRequest req) {
        List<HealthProvider> labs = partnerProvidersForUser(communityId, partnerUserId, ProviderCategory.DIAGNOSTIC_CENTER);
        if (labs.isEmpty()) {
            throw new AccessDeniedException("Only a linked diagnostic lab partner can create lab packages.");
        }
        HealthProvider lab = req.providerId() == null
                ? labs.get(0)
                : labs.stream().filter(p -> req.providerId().equals(p.getId())).findFirst()
                        .orElseThrow(() -> new AccessDeniedException("That lab does not belong to your account."));
        List<String> tests = req.testsIncluded() == null
                ? List.of()
                : req.testsIncluded().stream().map(String::trim).filter(s -> !s.isEmpty()).toList();
        int origPrice = req.originalPrice() != null && req.originalPrice() >= req.price()
                ? req.originalPrice()
                : req.price();

        HealthLabPackage saved = labPackages.save(HealthLabPackage.builder()
                .tenantId(communityId)
                .providerId(lab.getId())
                .name(req.name().trim())
                .category(req.category() == null || req.category().isBlank() ? "GENERAL" : req.category().trim())
                .price(req.price())
                .originalPrice(origPrice)
                .testsIncluded(String.join("\n", tests))
                .testCount(Math.max(1, tests.size()))
                .reportTurnaroundHours(req.reportTurnaroundHours() == null ? 24 : req.reportTurnaroundHours())
                .fastingRequired(Boolean.TRUE.equals(req.fastingRequired()))
                .fastingHours(req.fastingHours())
                .isActive(true)
                .build());
        return toPackageView(saved, lab.getName());
    }

    public LabPackageView setPackageActive(Long communityId, Long partnerUserId, Long packageId, boolean active) {
        HealthLabPackage pkg = labPackages.findById(packageId)
                .filter(p -> communityId.equals(p.getTenantId()))
                .orElseThrow(() -> new IllegalArgumentException("Lab package not found."));
        HealthProvider lab = providers.findById(pkg.getProviderId())
                .filter(p -> partnerUserId.equals(p.getAppUserId()))
                .orElseThrow(() -> new AccessDeniedException("That lab package does not belong to your account."));
        pkg.setIsActive(active);
        return toPackageView(labPackages.save(pkg), lab.getName());
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private HealthProvider partnerIn(Long communityId, Long partnerId) {
        return providers.findById(partnerId)
                .filter(p -> communityId.equals(p.getTenantId()) && PARTNER_CATEGORIES.contains(p.getCategory()))
                .orElseThrow(() -> new IllegalArgumentException("Health partner not found."));
    }

    private List<HealthProvider> partnerProvidersForUser(Long communityId, Long userId, ProviderCategory category) {
        return providers.findByTenantIdAndAppUserIdAndIsActiveTrue(communityId, userId).stream()
                .filter(p -> PARTNER_CATEGORIES.contains(p.getCategory()))
                .filter(p -> category == null || p.getCategory() == category)
                .toList();
    }

    private HealthLabHomeCollection ownedLabBooking(Long communityId, Long partnerUserId, UUID bookingUuid) {
        HealthLabHomeCollection booking = labCollections.findByBookingUuid(bookingUuid)
                .filter(b -> communityId.equals(b.getTenantId()))
                .orElseThrow(() -> new IllegalArgumentException("Lab booking not found."));
        if (booking.getProviderId() == null) {
            throw new AccessDeniedException("Booking has no assigned lab partner.");
        }
        providers.findById(booking.getProviderId())
                .filter(p -> partnerUserId.equals(p.getAppUserId()))
                .orElseThrow(() -> new AccessDeniedException("Not this partner's lab booking."));
        return booking;
    }

    private HealthHomecareBooking ownedHomecareBooking(Long communityId, Long partnerUserId, UUID bookingUuid) {
        HealthHomecareBooking booking = homecareBookings.findByBookingUuid(bookingUuid)
                .filter(b -> communityId.equals(b.getTenantId()))
                .orElseThrow(() -> new IllegalArgumentException("Home-care booking not found."));
        providers.findById(booking.getProviderId())
                .filter(p -> partnerUserId.equals(p.getAppUserId()))
                .orElseThrow(() -> new AccessDeniedException("Not this partner's home-care booking."));
        return booking;
    }

    private HealthPartnerAdminView toAdminView(HealthProvider p) {
        String accountName = p.getAppUserId() == null ? null
                : users.findById(p.getAppUserId()).map(u -> Objects.toString(u.getFullName(), "")).orElse(null);
        long packageCount = p.getCategory() == ProviderCategory.DIAGNOSTIC_CENTER
                ? labPackages.countByProviderIdAndIsActiveTrue(p.getId())
                : 0;
        return new HealthPartnerAdminView(
                p.getId(), p.getCategory(), p.getName(), p.getPrimaryPhone(), p.getOfficialEmail(),
                p.getAddress(), p.getBioSummary(), p.getServiceRole(), p.getHourlyRate(), p.getDailyRate(),
                Boolean.TRUE.equals(p.getIsVerified()), accountName, packageCount);
    }

    private LabPackageView toPackageView(HealthLabPackage pkg, String providerName) {
        List<String> tests = pkg.getTestsIncluded() == null || pkg.getTestsIncluded().isBlank()
                ? List.of()
                : Arrays.stream(pkg.getTestsIncluded().split("\n")).map(String::trim).filter(s -> !s.isEmpty()).toList();
        return new LabPackageView(
                String.valueOf(pkg.getId()),
                pkg.getProviderId(),
                providerName,
                pkg.getName(),
                pkg.getCategory(),
                pkg.getPrice(),
                pkg.getOriginalPrice() != null ? pkg.getOriginalPrice() : pkg.getPrice(),
                pkg.getTestCount() != null ? pkg.getTestCount() : Math.max(1, tests.size()),
                tests,
                true,
                Boolean.TRUE.equals(pkg.getFastingRequired()),
                pkg.getFastingHours(),
                pkg.getReportTurnaroundHours() != null ? pkg.getReportTurnaroundHours() : 24);
    }

    private HomecareProviderView toHomecareProviderView(HealthProvider p) {
        return new HomecareProviderView(
                String.valueOf(p.getId()),
                p.getName(),
                p.getServiceRole() != null && !p.getServiceRole().isBlank() ? p.getServiceRole() : "Nurse",
                5,
                p.getTrustScore() != null ? p.getTrustScore().doubleValue() : 5.0,
                Boolean.TRUE.equals(p.getIsVerified()),
                Objects.toString(p.getPrimaryPhone(), ""),
                defaultRate(p.getDailyRate(), 1200),
                defaultRate(p.getHourlyRate(), 300),
                true,
                p.getBioSummary() != null && !p.getBioSummary().isBlank()
                        ? p.getBioSummary()
                        : Objects.toString(p.getAddress(), "Verified society home-care partner"));
    }

    private PartnerLabBookingView toPartnerLabBookingView(HealthLabHomeCollection b) {
        Optional<AppUser> resident = b.getResidentUserId() == null ? Optional.empty() : users.findById(b.getResidentUserId());
        return new PartnerLabBookingView(
                b.getBookingUuid(), b.getProviderId(), b.getPackageName(),
                b.getCollectionDate(), b.getCollectionSlot(), b.getAddress(),
                b.getSpecialInstructions(), b.getPrice(), b.getStatus(),
                b.getPhlebotomistName(), b.getPhlebotomistPhone(), b.getReportUrl(),
                b.getCreatedAt(),
                resident.map(AppUser::getFullName).orElse(null),
                resident.map(AppUser::getPhone).orElse(null));
    }

    private HomecareBookingView toHomecareBookingView(HealthHomecareBooking b, String providerName) {
        Optional<AppUser> resident = users.findById(b.getResidentUserId());
        String resolvedProviderName = providerName != null ? providerName
                : providers.findById(b.getProviderId()).map(HealthProvider::getName).orElse(null);
        return new HomecareBookingView(
                b.getBookingUuid(), b.getProviderId(), resolvedProviderName,
                b.getPatientName(), b.getServiceType(), b.getShiftType(),
                b.getServiceDate(), b.getStartTime(), b.getAddress(), b.getNotes(),
                b.getFee() != null ? b.getFee() : 0, b.getStatus(),
                b.getCaregiverName(), b.getCaregiverPhone(),
                resident.map(AppUser::getFullName).orElse(null),
                resident.map(AppUser::getPhone).orElse(null),
                b.getCreatedAt());
    }

    private Map<Long, String> providerNames(Collection<Long> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        Map<Long, String> map = new HashMap<>();
        for (HealthProvider p : providers.findAllById(ids)) {
            map.put(p.getId(), p.getName());
        }
        return map;
    }

    private static int defaultRate(Integer val, int fallback) {
        return val != null && val > 0 ? val : fallback;
    }

    private static String trimToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
