package com.manacommunity.api.parking.service;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.parking.entity.*;
import com.manacommunity.api.parking.repository.*;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Service
@RequiredArgsConstructor
public class ParkingCommunityOperationsService {

    private final ParkingSlotRepository slotRepo;
    private final ParkingSpotRepository spotRepo;
    private final ParkingSlotReservationRepository reservationRepo;
    private final ParkingMarketplaceListingRepository listingRepo;
    private final ParkingMarketplaceBookingRepository bookingRepo;
    private final ParkingViolationRecordRepository violationRepo;
    private final ParkingWhitelistEntryRepository whitelistRepo;
    private final ParkingWaitlistEntryRepository waitlistRepo;
    private final ParkingSwapRequestRepository swapRepo;

    @Transactional
    public Map<String, Object> reserveSlot(AppUser caller, Map<String, Object> body) {
        Long communityId = requireCommunityId(caller);
        Long slotId = body != null && body.get("slotId") != null ? Long.valueOf(String.valueOf(body.get("slotId"))) : null;
        if (slotId != null) {
            ParkingSlot slot = slotRepo.findById(slotId)
                    .orElseThrow(() -> new ResourceNotFoundException("ParkingSlot", slotId));
            if (slot.getCommunity() == null || !communityId.equals(slot.getCommunity().getId())) {
                throw new UnauthorizedActionException("Access denied: parking slot belongs to another community");
            }
        }
        String vehicleNumber = requireNonBlank(body, "vehicleNumber", "Vehicle number is required");
        Instant from = parseInstantOrDefault(body != null ? body.get("reservedFrom") : null, Instant.now());
        Instant until = parseInstantOrDefault(body != null ? body.get("reservedUntil") : null, from.plus(4, ChronoUnit.HOURS));
        if (!until.isAfter(from)) {
            throw new InvalidInputException("reservedUntil must be after reservedFrom");
        }
        ParkingSlotReservation saved = reservationRepo.save(ParkingSlotReservation.builder()
                .communityId(communityId)
                .slotId(slotId)
                .userId(caller.getId())
                .flatNumber(caller.getFlatNo())
                .vehicleNumber(vehicleNumber.toUpperCase(Locale.ROOT))
                .reservedFrom(from)
                .reservedUntil(until)
                .status("CONFIRMED")
                .notes(str(body != null ? body.get("notes") : null))
                .build());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", saved.getId());
        out.put("slotId", saved.getSlotId());
        out.put("vehicleNumber", saved.getVehicleNumber());
        out.put("reservedFrom", saved.getReservedFrom());
        out.put("reservedUntil", saved.getReservedUntil());
        out.put("status", saved.getStatus());
        return out;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getOccupancy(Long communityId) {
        long totalSlots = slotRepo.countByCommunityId(communityId);
        long availableSlots = slotRepo.countByCommunityIdAndStatus(communityId, ParkingSlot.SlotStatus.AVAILABLE);
        long occupiedSlots = slotRepo.countByCommunityIdAndStatus(communityId, ParkingSlot.SlotStatus.OCCUPIED);
        long reservedCount = reservationRepo.countByCommunityIdAndStatus(communityId, "CONFIRMED");
        long totalSpots = spotRepo.countByCommunityId(communityId);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("communityId", communityId);
        out.put("totalSlots", totalSlots);
        out.put("availableSlots", availableSlots);
        out.put("occupiedSlots", occupiedSlots);
        out.put("activeReservations", reservedCount);
        out.put("totalSpots", totalSpots);
        out.put("occupancyRate", totalSlots > 0 ? Math.round((occupiedSlots * 100.0) / totalSlots) : 0);
        return out;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getAnalytics(Long communityId, String period) {
        Map<String, Object> out = new LinkedHashMap<>(getOccupancy(communityId));
        out.put("period", period != null && !period.isBlank() ? period : "CURRENT");
        out.put("totalViolations", violationRepo.countByCommunityId(communityId));
        out.put("openViolations", violationRepo.countByCommunityIdAndStatus(communityId, "REPORTED"));
        out.put("waitlistCount", waitlistRepo.countByCommunityIdAndStatus(communityId, "WAITING"));
        return out;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getMarketplaceListings(Long communityId) {
        return listingRepo.findByCommunityIdOrderByCreatedAtDesc(communityId).stream()
                .map(this::toListingMap)
                .toList();
    }

    @Transactional
    public Map<String, Object> createMarketplaceListing(AppUser caller, Map<String, Object> body) {
        Long communityId = requireCommunityId(caller);
        String spotNumber = requireNonBlank(body, "spotNumber", "Spot number is required");
        String level = strOrDefault(body != null ? body.get("level") : null, "Basement 1");
        LocalDate startDate = parseDateOrDefault(body != null ? body.get("startDate") : null, LocalDate.now());
        LocalDate endDate = parseDateOrDefault(body != null ? body.get("endDate") : null, startDate.plusDays(7));
        if (endDate.isBefore(startDate)) {
            throw new InvalidInputException("endDate cannot precede startDate");
        }
        BigDecimal rate = parseBigDecimalOrDefault(body != null ? body.get("rateINR") : null, BigDecimal.ZERO);
        ParkingMarketplaceListing saved = listingRepo.save(ParkingMarketplaceListing.builder()
                .communityId(communityId)
                .spotNumber(spotNumber)
                .levelName(level)
                .spotType(strOrDefault(body != null ? body.get("spotType") : null, "CAR"))
                .hasEvCharger(Boolean.parseBoolean(String.valueOf(body != null ? body.get("hasEVCharger") : false)))
                .ownerUserId(caller.getId())
                .ownerName(strOrDefault(caller.getFullName(), "Resident"))
                .ownerFlat(strOrDefault(caller.getFlatNo(), "Resident"))
                .startDate(startDate)
                .endDate(endDate)
                .pricingType(strOrDefault(body != null ? body.get("pricingType") : null, "DAILY_RATE"))
                .rateInr(rate)
                .status("AVAILABLE")
                .notes(str(body != null ? body.get("notes") : null))
                .build());
        return toListingMap(saved);
    }

    @Transactional
    public Map<String, Object> bookMarketplaceListing(AppUser caller, Map<String, Object> body) {
        Long communityId = requireCommunityId(caller);
        String rawListingId = requireNonBlank(body, "listingId", "listingId is required");
        Long listingId = Long.valueOf(rawListingId);
        ParkingMarketplaceListing listing = listingRepo.findByIdAndCommunityId(listingId, communityId)
                .orElseThrow(() -> new ResourceNotFoundException("ParkingMarketplaceListing", listingId));
        if (!"AVAILABLE".equalsIgnoreCase(listing.getStatus())) {
            throw new InvalidInputException("Parking listing is no longer available");
        }
        String vehicleNumber = requireNonBlank(body, "vehicleNumber", "vehicleNumber is required");
        LocalDate startDate = parseDateOrDefault(body != null ? body.get("startDate") : null, listing.getStartDate());
        LocalDate endDate = parseDateOrDefault(body != null ? body.get("endDate") : null, listing.getEndDate());
        if (endDate.isBefore(startDate)) {
            throw new InvalidInputException("endDate cannot precede startDate");
        }
        int totalDays = (int) Math.max(1L, ChronoUnit.DAYS.between(startDate, endDate) + 1);
        BigDecimal totalAmount = listing.getRateInr().multiply(BigDecimal.valueOf(totalDays));

        listing.setStatus("BOOKED");
        listingRepo.save(listing);

        ParkingMarketplaceBooking saved = bookingRepo.save(ParkingMarketplaceBooking.builder()
                .communityId(communityId)
                .listingId(listing.getId())
                .spotNumber(listing.getSpotNumber())
                .levelName(listing.getLevelName())
                .ownerFlat(listing.getOwnerFlat())
                .ownerName(listing.getOwnerName())
                .borrowerUserId(caller.getId())
                .borrowerFlat(strOrDefault(caller.getFlatNo(), "Resident"))
                .borrowerName(strOrDefault(caller.getFullName(), "Resident"))
                .vehicleNumber(vehicleNumber.toUpperCase(Locale.ROOT))
                .startDate(startDate)
                .endDate(endDate)
                .totalDays(totalDays)
                .totalAmountInr(totalAmount)
                .status("CONFIRMED")
                .anprWhitelisted(true)
                .bookingCode("PKB-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT))
                .build());
        return toMarketplaceBookingMap(saved);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> myMarketplaceBookings(AppUser caller) {
        Long communityId = requireCommunityId(caller);
        return bookingRepo.findByCommunityIdAndBorrowerUserIdOrderByCreatedAtDesc(communityId, caller.getId()).stream()
                .map(this::toMarketplaceBookingMap)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getViolations(Long communityId) {
        return violationRepo.findByCommunityIdOrderByReportedAtDesc(communityId).stream()
                .map(this::toViolationMap)
                .toList();
    }

    @Transactional
    public Map<String, Object> reportViolation(AppUser caller, Map<String, Object> body) {
        Long communityId = requireCommunityId(caller);
        String vehicle = requireNonBlank(body, "offendingVehicleNumber", "offendingVehicleNumber is required");
        String violationType = requireNonBlank(body, "violationType", "violationType is required");
        ParkingViolationRecord saved = violationRepo.save(ParkingViolationRecord.builder()
                .communityId(communityId)
                .spotNumber(str(body != null ? body.get("spotNumber") : null))
                .levelName(str(body != null ? body.get("level") : null))
                .offendingVehicleNumber(vehicle.toUpperCase(Locale.ROOT))
                .reporterUserId(caller.getId())
                .reporterFlat(caller.getFlatNo())
                .violationType(violationType)
                .severity(strOrDefault(body != null ? body.get("severity") : null, "MODERATE"))
                .status("REPORTED")
                .remarks(str(body != null ? body.get("remarks") : null))
                .imageUrl(str(body != null ? body.get("imageUrl") : null))
                .build());
        return toViolationMap(saved);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getWhitelist(Long communityId) {
        return whitelistRepo.findByCommunityIdOrderByCreatedAtDesc(communityId).stream()
                .map(e -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", e.getId());
                    m.put("vehicleNumber", e.getVehicleNumber());
                    m.put("ownerName", e.getOwnerName());
                    m.put("flatNumber", e.getFlatNumber());
                    m.put("vehicleType", e.getVehicleType());
                    m.put("validUntil", e.getValidUntil());
                    m.put("status", e.getStatus());
                    m.put("notes", e.getNotes());
                    m.put("createdAt", e.getCreatedAt());
                    return m;
                })
                .toList();
    }

    @Transactional
    public Map<String, Object> addToWhitelist(AppUser caller, Map<String, Object> body) {
        Long communityId = requireCommunityId(caller);
        String vehicle = requireNonBlank(body, "vehicleNumber", "vehicleNumber is required");
        ParkingWhitelistEntry saved = whitelistRepo.save(ParkingWhitelistEntry.builder()
                .communityId(communityId)
                .userId(caller.getId())
                .vehicleNumber(vehicle.toUpperCase(Locale.ROOT))
                .ownerName(strOrDefault(body != null ? body.get("ownerName") : null, caller.getFullName()))
                .flatNumber(strOrDefault(body != null ? body.get("flatNumber") : null, caller.getFlatNo()))
                .vehicleType(strOrDefault(body != null ? body.get("vehicleType") : null, "CAR"))
                .validUntil(parseInstantOrDefault(body != null ? body.get("validUntil") : null, null))
                .status("ACTIVE")
                .notes(str(body != null ? body.get("notes") : null))
                .build());
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", saved.getId());
        m.put("vehicleNumber", saved.getVehicleNumber());
        m.put("ownerName", saved.getOwnerName());
        m.put("flatNumber", saved.getFlatNumber());
        m.put("vehicleType", saved.getVehicleType());
        m.put("status", saved.getStatus());
        m.put("createdAt", saved.getCreatedAt());
        return m;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getWaitlist(Long communityId) {
        List<ParkingWaitlistEntry> list = waitlistRepo.findByCommunityIdAndStatusOrderByCreatedAtAsc(communityId, "WAITING");
        List<Map<String, Object>> out = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            out.add(toWaitlistMap(list.get(i), i + 1));
        }
        return out;
    }

    @Transactional
    public Map<String, Object> joinWaitlist(AppUser caller, Map<String, Object> body) {
        Long communityId = requireCommunityId(caller);
        ParkingWaitlistEntry saved = waitlistRepo.save(ParkingWaitlistEntry.builder()
                .communityId(communityId)
                .userId(caller.getId())
                .residentName(strOrDefault(caller.getFullName(), "Resident"))
                .residentFlat(caller.getFlatNo())
                .vehicleType(strOrDefault(body != null ? body.get("vehicleType") : null, "CAR"))
                .preferredLevel(strOrDefault(body != null ? body.get("preferredLevel") : null, "ANY"))
                .notes(str(body != null ? body.get("notes") : null))
                .status("WAITING")
                .build());
        int pos = (int) waitlistRepo.countByCommunityIdAndStatus(communityId, "WAITING");
        return toWaitlistMap(saved, Math.max(1, pos));
    }

    @Transactional
    public Map<String, Object> leaveWaitlist(AppUser caller, boolean managesParking, Long id) {
        Long communityId = requireCommunityId(caller);
        ParkingWaitlistEntry entry = waitlistRepo.findByIdAndCommunityId(id, communityId)
                .orElseThrow(() -> new ResourceNotFoundException("ParkingWaitlistEntry", id));
        if (!managesParking && !caller.getId().equals(entry.getUserId())) {
            throw new UnauthorizedActionException("Access denied: cannot remove another resident's waitlist entry");
        }
        waitlistRepo.delete(entry);
        return Map.of("deleted", true, "id", id);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getSwapRequests(Long communityId) {
        return swapRepo.findByCommunityIdOrderByCreatedAtDesc(communityId).stream()
                .map(this::toSwapMap)
                .toList();
    }

    @Transactional
    public Map<String, Object> requestSwap(AppUser caller, Map<String, Object> body) {
        Long communityId = requireCommunityId(caller);
        String targetSpot = requireNonBlank(body, "targetSpotNumber", "targetSpotNumber is required");
        String targetFlat = requireNonBlank(body, "targetOwnerFlat", "targetOwnerFlat is required");
        ParkingSwapRequest saved = swapRepo.save(ParkingSwapRequest.builder()
                .communityId(communityId)
                .requesterUserId(caller.getId())
                .requesterName(strOrDefault(caller.getFullName(), "Resident"))
                .requesterFlat(caller.getFlatNo())
                .currentSpotNumber(str(body != null ? body.get("currentSpotNumber") : null))
                .currentLevel(str(body != null ? body.get("currentLevel") : null))
                .targetSpotNumber(targetSpot)
                .targetLevel(str(body != null ? body.get("targetLevel") : null))
                .targetOwnerFlat(targetFlat)
                .reason(str(body != null ? body.get("reason") : null))
                .status("PENDING_NEIGHBOR")
                .build());
        return toSwapMap(saved);
    }

    @Transactional
    public Map<String, Object> respondToSwap(AppUser caller, boolean managesParking, Long id, Map<String, Object> body) {
        Long communityId = requireCommunityId(caller);
        ParkingSwapRequest swap = swapRepo.findByIdAndCommunityId(id, communityId)
                .orElseThrow(() -> new ResourceNotFoundException("ParkingSwapRequest", id));
        boolean isTargetResident = caller.getFlatNo() != null
                && caller.getFlatNo().trim().equalsIgnoreCase(swap.getTargetOwnerFlat());
        if (!managesParking && !isTargetResident && !caller.getId().equals(swap.getRequesterUserId())) {
            throw new UnauthorizedActionException("Access denied: you cannot respond to this swap request");
        }
        String action = strOrDefault(body != null ? body.get("status") : null,
                strOrDefault(body != null ? body.get("action") : null, "ACCEPTED")).toUpperCase(Locale.ROOT);
        if (!Set.of("ACCEPTED", "REJECTED", "ADMIN_APPROVED", "CANCELLED").contains(action)) {
            throw new InvalidInputException("Invalid swap response status: " + action);
        }
        swap.setStatus(action);
        swap.setRespondedByUserId(caller.getId());
        swap.setRespondedAt(Instant.now());
        return toSwapMap(swapRepo.save(swap));
    }

    private Map<String, Object> toListingMap(ParkingMarketplaceListing l) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", String.valueOf(l.getId()));
        m.put("spotId", l.getSpotId());
        m.put("spotNumber", l.getSpotNumber());
        m.put("level", l.getLevelName());
        m.put("spotType", l.getSpotType());
        m.put("hasEVCharger", l.isHasEvCharger());
        m.put("ownerName", l.getOwnerName());
        m.put("ownerFlat", l.getOwnerFlat());
        m.put("startDate", l.getStartDate().toString());
        m.put("endDate", l.getEndDate().toString());
        m.put("pricingType", l.getPricingType());
        m.put("rateINR", l.getRateInr());
        m.put("status", l.getStatus());
        m.put("notes", l.getNotes());
        m.put("createdAt", l.getCreatedAt().toString());
        return m;
    }

    private Map<String, Object> toMarketplaceBookingMap(ParkingMarketplaceBooking b) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", String.valueOf(b.getId()));
        m.put("listingId", String.valueOf(b.getListingId()));
        m.put("spotNumber", b.getSpotNumber());
        m.put("level", b.getLevelName());
        m.put("ownerFlat", b.getOwnerFlat());
        m.put("ownerName", b.getOwnerName());
        m.put("borrowerFlat", b.getBorrowerFlat());
        m.put("borrowerName", b.getBorrowerName());
        m.put("vehicleNumber", b.getVehicleNumber());
        m.put("startDate", b.getStartDate().toString());
        m.put("endDate", b.getEndDate().toString());
        m.put("totalDays", b.getTotalDays());
        m.put("totalAmountINR", b.getTotalAmountInr());
        m.put("status", b.getStatus());
        m.put("anprWhitelisted", b.isAnprWhitelisted());
        m.put("bookingCode", b.getBookingCode());
        m.put("createdAt", b.getCreatedAt().toString());
        return m;
    }

    private Map<String, Object> toViolationMap(ParkingViolationRecord v) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", String.valueOf(v.getId()));
        m.put("spotNumber", strOrDefault(v.getSpotNumber(), "—"));
        m.put("level", strOrDefault(v.getLevelName(), "—"));
        m.put("offendingVehicleNumber", v.getOffendingVehicleNumber());
        m.put("reporterFlat", strOrDefault(v.getReporterFlat(), "Security Gate"));
        m.put("violationType", v.getViolationType());
        m.put("severity", v.getSeverity());
        m.put("status", v.getStatus());
        m.put("fineAmountINR", v.getFineAmountInr());
        m.put("timestamp", v.getReportedAt().toString());
        m.put("remarks", strOrDefault(v.getRemarks(), ""));
        m.put("imageUrl", v.getImageUrl());
        return m;
    }

    private Map<String, Object> toWaitlistMap(ParkingWaitlistEntry w, int pos) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", String.valueOf(w.getId()));
        m.put("residentName", w.getResidentName());
        m.put("residentFlat", strOrDefault(w.getResidentFlat(), ""));
        m.put("vehicleType", w.getVehicleType());
        m.put("preferredLevel", w.getPreferredLevel());
        m.put("queuePosition", pos);
        m.put("requestDate", w.getCreatedAt().toString());
        m.put("status", w.getStatus());
        return m;
    }

    private Map<String, Object> toSwapMap(ParkingSwapRequest s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", String.valueOf(s.getId()));
        m.put("requesterName", s.getRequesterName());
        m.put("requesterFlat", strOrDefault(s.getRequesterFlat(), ""));
        m.put("currentSpotNumber", strOrDefault(s.getCurrentSpotNumber(), "Unassigned"));
        m.put("currentLevel", strOrDefault(s.getCurrentLevel(), "—"));
        m.put("targetSpotNumber", s.getTargetSpotNumber());
        m.put("targetLevel", strOrDefault(s.getTargetLevel(), "—"));
        m.put("targetOwnerFlat", s.getTargetOwnerFlat());
        m.put("reason", strOrDefault(s.getReason(), ""));
        m.put("status", s.getStatus());
        m.put("createdAt", s.getCreatedAt().toString());
        return m;
    }

    private static Long requireCommunityId(AppUser caller) {
        if (caller == null || caller.getCommunity() == null || caller.getCommunity().getId() == null) {
            throw new InvalidInputException("Community membership is required");
        }
        return caller.getCommunity().getId();
    }

    private static String requireNonBlank(Map<String, Object> body, String key, String message) {
        String val = body != null ? str(body.get(key)) : null;
        if (val == null || val.isBlank()) throw new InvalidInputException(message);
        return val.trim();
    }

    private static String str(Object o) {
        return o == null ? null : String.valueOf(o).trim();
    }

    private static String strOrDefault(Object o, String fallback) {
        String s = str(o);
        return s == null || s.isBlank() ? fallback : s;
    }

    private static Instant parseInstantOrDefault(Object raw, Instant fallback) {
        String s = str(raw);
        if (s == null || s.isBlank()) return fallback;
        return Instant.parse(s);
    }

    private static LocalDate parseDateOrDefault(Object raw, LocalDate fallback) {
        String s = str(raw);
        if (s == null || s.isBlank()) return fallback;
        return LocalDate.parse(s);
    }

    private static BigDecimal parseBigDecimalOrDefault(Object raw, BigDecimal fallback) {
        String s = str(raw);
        if (s == null || s.isBlank()) return fallback;
        return new BigDecimal(s);
    }
}
