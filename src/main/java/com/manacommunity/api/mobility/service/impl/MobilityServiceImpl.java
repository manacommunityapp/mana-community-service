package com.manacommunity.api.mobility.service.impl;

import com.manacommunity.api.mobility.dto.*;
import com.manacommunity.api.mobility.model.*;
import com.manacommunity.api.mobility.repository.*;
import com.manacommunity.api.mobility.service.MobilityDriverLocationCacheService;
import com.manacommunity.api.mobility.service.MobilityService;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.trip.engine.CommuteMatchingEngine;
import com.manacommunity.api.service.ExpoPushService;
import com.manacommunity.api.storage.FileStorageService;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional
public class MobilityServiceImpl implements MobilityService {

    private final MobilityTripRepository         tripRepo;
    private final MobilityDriverRepository       driverRepo;
    private final MobilityDriverDocumentRepository docRepo;
    private final MobilityVehicleRepository      vehicleRepo;
    private final MobilityDriverOfferRepository  offerRepo;
    private final MobilityCarpoolOfferRepository carpoolRepo;
    private final MobilityCarpoolBookingRepository carpoolBookingRepo;
    private final MobilityJourneySlotRepository journeySlotRepo;
    private final MobilityJourneyMatchRepository journeyMatchRepo;
    private final MobilityAirportRideRequestRepository airportRequestRepo;
    private final MobilityServiceZoneRepository    serviceZoneRepo;
    private final CommunityRepository            communityRepo;
    private final CommuteMatchingEngine          matchingEngine;
    private final ExpoPushService                expoPushService;
    private final FileStorageService             fileStorageService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private MobilityDriverLocationCacheService   locationCacheService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private org.springframework.context.ApplicationEventPublisher eventPublisher;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.platform.sqs.SqsMessagePublisher sqsMessagePublisher;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.platform.sqs.SqsProperties sqsProperties;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.mobility.sqs.MobilityEventsSqsHandler mobilityEventsSqsHandler;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.mobility.service.MobilityPaymentCallbackService mobilityPaymentCallbackService;

    // ── Fare rates ────────────────────────────────────────────────
    private static final BigDecimal BASE_FARE       = new BigDecimal("20");
    private static final BigDecimal RATE_PER_KM_BIKE  = new BigDecimal("4");
    private static final BigDecimal RATE_PER_KM_AUTO  = new BigDecimal("8");
    private static final BigDecimal RATE_PER_KM_CAB   = new BigDecimal("12");
    private static final BigDecimal RATE_PER_KM_POOL  = new BigDecimal("5");
    private static final BigDecimal TAX_RATE         = new BigDecimal("0.05");
    private static final int OFFER_TTL_SECONDS       = 35;

    // ── Passenger ─────────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public MobilityFareQuoteDto getFareQuote(AppUser user, FareQuoteRequest req) {
        double distKm = matchingEngine.calculateDistanceKm(
                req.getPickupLat(), req.getPickupLng(), req.getDestLat(), req.getDestLng());

        BigDecimal ratePerKm = rateForType(req.getServiceType());
        BigDecimal base      = BASE_FARE;
        BigDecimal dist      = ratePerKm.multiply(BigDecimal.valueOf(distKm)).setScale(2, RoundingMode.HALF_UP);
        BigDecimal duration  = BigDecimal.ZERO;
        BigDecimal subtotal  = base.add(dist).add(duration);
        BigDecimal taxes     = subtotal.multiply(TAX_RATE).setScale(2, RoundingMode.HALF_UP);
        BigDecimal total     = subtotal.add(taxes).setScale(2, RoundingMode.HALF_UP);
        int eta              = Math.max(5, (int) (distKm / 0.5));  // rough: 30km/h avg

        return MobilityFareQuoteDto.builder()
                .quoteId(UUID.randomUUID().toString())
                .baseFare(base)
                .distanceFare(dist)
                .durationFare(duration)
                .taxes(taxes)
                .total(total)
                .distanceKm(Math.round(distKm * 10.0) / 10.0)
                .etaMinutes(eta)
                .expiresAt(Instant.now().plusSeconds(300).toEpochMilli())
                .build();
    }

    @Override
    public MobilityTripDto requestRide(AppUser user, CreateMobilityTripRequest req) {
        if (tripRepo.existsByPassengerIdAndIdempotencyKey(user.getId(), req.getIdempotencyKey())) {
            // Idempotent re-submit: return the existing trip
            return tripRepo.findActiveByPassenger(user.getId(), activeStatuses())
                    .map(this::toDto)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "Duplicate request"));
        }

        Community community = communityRepo.findById(user.getCommunity().getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Community not found"));

        MobilityServiceZone matchedZone = resolveAndEnforceServiceZone(
                community.getId(), req.getPickupLat(), req.getPickupLng(), req.getDestLat(), req.getDestLng());

        double distKm = matchingEngine.calculateDistanceKm(
                req.getPickupLat(), req.getPickupLng(), req.getDestLat(), req.getDestLng());

        BigDecimal ratePerKm = rateForType(req.getServiceType());
        BigDecimal base      = BASE_FARE;
        BigDecimal dist      = ratePerKm.multiply(BigDecimal.valueOf(distKm)).setScale(2, RoundingMode.HALF_UP);
        BigDecimal taxes     = base.add(dist).multiply(TAX_RATE).setScale(2, RoundingMode.HALF_UP);
        BigDecimal total     = base.add(dist).add(taxes).setScale(2, RoundingMode.HALF_UP);
        String paymentMethod = req.getPaymentMethod() != null ? req.getPaymentMethod().trim().toUpperCase() : "CASH";

        MobilityTrip trip = MobilityTrip.builder()
                .tripRef(generateRef())
                .community(community)
                .passenger(user)
                .serviceZone(matchedZone)
                .serviceType(req.getServiceType())
                .status(MobilityTripStatus.SEARCHING)
                .pickupLat(req.getPickupLat())
                .pickupLng(req.getPickupLng())
                .pickupAddress(req.getPickupAddress())
                .destLat(req.getDestLat())
                .destLng(req.getDestLng())
                .destAddress(req.getDestAddress())
                .pickupPin(generatePin())
                .idempotencyKey(req.getIdempotencyKey())
                .quoteId(req.getQuoteId())
                .baseFare(base)
                .distanceFare(dist)
                .durationFare(BigDecimal.ZERO)
                .taxes(taxes)
                .quotedTotal(total)
                .distanceKm(BigDecimal.valueOf(distKm).setScale(2, RoundingMode.HALF_UP))
                .etaMinutes(Math.max(5, (int)(distKm / 0.5)))
                .paymentMethod(paymentMethod)
                .paymentStatus("PENDING")
                .gateway("CASH".equals(paymentMethod) ? "CASH" : "CASHFREE")
                .promoCode(req.getPromoCode())
                .build();

        tripRepo.save(trip);
        dispatchToNearestDriver(trip);
        return toDto(trip);
    }

    @Override
    @Transactional(readOnly = true)
    public MobilityTripDto getActiveTrip(AppUser user) {
        return tripRepo.findActiveByPassenger(user.getId(), activeStatuses())
                .map(this::toDto)
                .orElse(null);
    }

    @Override
    @Transactional(readOnly = true)
    public MobilityTripDto getTrip(AppUser user, Long tripId) {
        return toDto(findTripForUser(user, tripId));
    }

    @Override
    @Transactional(readOnly = true)
    public Page<MobilityTripDto> getTripHistory(AppUser user, int page, int size) {
        return tripRepo.findByPassengerIdOrderByRequestedAtDesc(
                user.getId(), PageRequest.of(page, Math.min(size, 50))).map(this::toDto);
    }

    @Override
    public MobilityTripDto cancelTrip(AppUser user, Long tripId, CancelTripRequest req) {
        MobilityTrip trip = findTripForUser(user, tripId);
        if (!activeStatuses().contains(trip.getStatus())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Trip cannot be cancelled in status: " + trip.getStatus());
        }
        trip.setStatus(MobilityTripStatus.CANCELLED);
        trip.setCancelReason(req.getReason());
        trip.setCancelledAt(Instant.now());
        offerRepo.deleteByTripIdAndAcceptedIsNull(tripId);
        if (mobilityPaymentCallbackService != null) {
            mobilityPaymentCallbackService.refundTripOnCancellation(trip, req.getReason());
        }
        return toDto(tripRepo.save(trip));
    }

    @Override
    public void rateTrip(AppUser user, Long tripId, RateTripRequest req) {
        MobilityTrip trip = findTripForUser(user, tripId);
        if (trip.getStatus() != MobilityTripStatus.COMPLETED) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Can only rate completed trips");
        }
        trip.setPassengerRating(req.getRating().shortValue());
        // Update driver average asynchronously; simplified: recalc in-place
        if (trip.getDriver() != null) {
            MobilityDriver driver = trip.getDriver();
            long prior = driver.getTotalTrips();
            BigDecimal newAvg = driver.getAvgRating()
                    .multiply(BigDecimal.valueOf(prior))
                    .add(BigDecimal.valueOf(req.getRating()))
                    .divide(BigDecimal.valueOf(prior + 1), 2, RoundingMode.HALF_UP);
            driver.setAvgRating(newAvg);
            driverRepo.save(driver);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public MobilityStatsDto getPassengerStats(AppUser user) {
        List<MobilityTrip> all = tripRepo.findByPassengerIdOrderByRequestedAtDesc(user.getId(), PageRequest.of(0, 1000)).getContent();
        long completed  = all.stream().filter(t -> t.getStatus() == MobilityTripStatus.COMPLETED).count();
        long cancelled  = all.stream().filter(t -> t.getStatus() == MobilityTripStatus.CANCELLED).count();
        BigDecimal spend = all.stream()
                .filter(t -> t.getStatus() == MobilityTripStatus.COMPLETED)
                .map(t -> t.getFinalFare() != null ? t.getFinalFare() : t.getQuotedTotal())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return MobilityStatsDto.builder()
                .totalTrips(all.size())
                .completedTrips(completed)
                .cancelledTrips(cancelled)
                .totalSpend(spend)
                .avgRating(0)
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public List<MobilityServiceZoneDto> getServiceZones(AppUser user) {
        if (user.getCommunity() == null || user.getCommunity().getId() == null) {
            return List.of();
        }
        return serviceZoneRepo.findByCommunityIdAndActiveTrueOrderByNameAsc(user.getCommunity().getId())
                .stream()
                .map(this::toServiceZoneDto)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public MobilityReceiptDto getTripReceipt(AppUser user, Long tripId) {
        MobilityTrip trip = findTripForUser(user, tripId);
        BigDecimal total = trip.getFinalFare() != null ? trip.getFinalFare() : trip.getQuotedTotal();
        String receiptNo = trip.getReceiptNumber() != null ? trip.getReceiptNumber() : "MOB-RCP-" + trip.getTripRef();
        return MobilityReceiptDto.builder()
                .receiptNumber(receiptNo)
                .tripId(trip.getId())
                .tripRef(trip.getTripRef())
                .serviceType(trip.getServiceType().name())
                .paymentMethod(trip.getPaymentMethod())
                .paymentStatus(trip.getPaymentStatus())
                .gateway(trip.getGateway())
                .paymentOrderId(trip.getPaymentOrderId())
                .paymentRef(trip.getPaymentRef())
                .baseFare(trip.getBaseFare())
                .distanceFare(trip.getDistanceFare())
                .durationFare(trip.getDurationFare())
                .taxes(trip.getTaxes())
                .totalPaid(total)
                .refundStatus(trip.getRefundStatus())
                .refundAmount(trip.getRefundAmount())
                .paidAt(trip.getPaidAt())
                .pickupAddress(trip.getPickupAddress())
                .destAddress(trip.getDestAddress())
                .passengerName(trip.getPassenger() != null ? trip.getPassenger().getFullName() : null)
                .driverName(trip.getDriver() != null ? driverDisplayName(trip.getDriver()) : null)
                .build();
    }

    @Override
    public MobilityTripDto confirmTripPayment(AppUser user, Long tripId, String paymentOrderId, String paymentRef, String gateway) {
        MobilityTrip trip = findTripForUser(user, tripId);
        if (mobilityPaymentCallbackService != null) {
            mobilityPaymentCallbackService.confirmTripPayment(trip.getId(), paymentOrderId, paymentRef, gateway);
        } else {
            trip.setPaymentStatus("PAID");
            trip.setPaymentOrderId(paymentOrderId);
            trip.setPaymentRef(paymentRef);
            trip.setGateway(gateway);
            trip.setPaidAt(Instant.now());
            trip.setReceiptNumber("MOB-RCP-" + trip.getTripRef());
            tripRepo.save(trip);
        }
        return toDto(tripRepo.findById(tripId).orElse(trip));
    }

    // ── Driver ────────────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public MobilityDriverDto getMyDriverProfile(AppUser user) {
        return driverRepo.findByUserId(user.getId()).map(this::toDriverDto).orElse(null);
    }

    @Override
    public MobilityDriverDto registerDriver(AppUser user, RegisterDriverRequest req) {
        if (driverRepo.existsByUserId(user.getId())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Already registered as a driver");
        }
        MobilityServiceZone zone = resolveZoneForCommunity(user, req.getServiceZoneId());
        MobilityDriver driver = driverRepo.save(MobilityDriver.builder()
                .user(user)
                .status(MobilityDriverStatus.PENDING)
                .availability("OFFLINE")
                .serviceZone(zone)
                .build());

        vehicleRepo.save(MobilityVehicle.builder()
                .driver(driver)
                .vehicleType(req.getVehicleType())
                .model(req.getVehicleModel())
                .numberPlate(req.getVehicleNumberPlate())
                .color(req.getVehicleColor())
                .year(req.getVehicleYear())
                .active(true)
                .build());

        return toDriverDto(driver);
    }

    @Override
    public MobilityDriverDto assignDriverServiceZone(AppUser user, Long serviceZoneId) {
        MobilityDriver driver = requireDriver(user);
        MobilityServiceZone zone = resolveZoneForCommunity(user, serviceZoneId);
        driver.setServiceZone(zone);
        return toDriverDto(driverRepo.save(driver));
    }

    @Override
    public MobilityDriverDto setAvailability(AppUser user, String availability) {
        MobilityDriver driver = requireDriver(user);
        if (driver.getStatus() != MobilityDriverStatus.APPROVED) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Driver not approved yet");
        }
        String normalized = availability.toUpperCase();
        driver.setAvailability(normalized);
        MobilityDriver saved = driverRepo.save(driver);
        if (locationCacheService != null) {
            boolean online = "ONLINE".equals(normalized);
            var cached = locationCacheService.getLocation(saved.getId()).orElse(null);
            Double lat = cached != null ? cached.lat() : saved.getCurrentLat();
            Double lng = cached != null ? cached.lng() : saved.getCurrentLng();
            locationCacheService.updateAvailabilityIndex(saved.getId(), online, lat, lng);
        }
        return toDriverDto(saved);
    }

    @Override
    public MobilityDriverDto updateDriverLocation(AppUser user, double latitude, double longitude) {
        MobilityDriver driver = requireDriver(user);
        if (driver.getStatus() != MobilityDriverStatus.APPROVED) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Driver not approved yet");
        }
        if (locationCacheService != null) {
            boolean isOnline = "ONLINE".equalsIgnoreCase(driver.getAvailability());
            if (locationCacheService.updateLocation(driver.getId(), latitude, longitude, isOnline)) {
                // Skip DB write on high-frequency GPS pings; scheduler flushes every 30s
                return toDriverDto(driver);
            }
        }
        driver.setCurrentLat(latitude);
        driver.setCurrentLng(longitude);
        driver.setLocationUpdatedAt(Instant.now());
        return toDriverDto(driverRepo.save(driver));
    }

    @Override
    @Transactional(readOnly = true)
    public List<MobilityDriverDocumentDto> getMyDocuments(AppUser user) {
        MobilityDriver driver = requireDriver(user);
        return docRepo.findByDriverId(driver.getId()).stream().map(this::toDocDto).collect(Collectors.toList());
    }

    @Override
    public MobilityDriverDocumentDto uploadDocument(AppUser user, String docType, MultipartFile file) {
        MobilityDriver driver = requireDriver(user);
        if (file == null || file.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Document file is required");
        }
        MobilityDocumentType documentType;
        try {
            documentType = MobilityDocumentType.valueOf(docType.toUpperCase());
        } catch (Exception ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported document type");
        }
        String fileUrl = fileStorageService.store(file, user.getId(), "mobility/driver/" + driver.getId()).url();
        MobilityDriverDocument doc = docRepo.save(MobilityDriverDocument.builder()
                .driver(driver)
                .docType(documentType)
                .fileUrl(fileUrl)
                .status(MobilityDocumentStatus.PENDING)
                .build());
        return toDocDto(doc);
    }

    @Override
    @Transactional(readOnly = true)
    public List<MobilityVehicleDto> getMyVehicles(AppUser user) {
        MobilityDriver driver = requireDriver(user);
        return vehicleRepo.findByDriverIdAndActiveTrue(driver.getId()).stream().map(this::toVehicleDto).collect(Collectors.toList());
    }

    @Override
    @Transactional(readOnly = true)
    public DriverEarningsSummaryDto getMyEarnings(AppUser user) {
        MobilityDriver driver = requireDriver(user);
        List<MobilityTrip> completed = tripRepo.findByDriverIdOrderByRequestedAtDesc(driver.getId())
                .stream()
                .filter(t -> t.getStatus() == MobilityTripStatus.COMPLETED)
                .collect(Collectors.toList());

        Instant today = LocalDate.now(ZoneOffset.UTC).atStartOfDay().toInstant(ZoneOffset.UTC);
        Instant weekAgo = today.minusSeconds(7 * 86400L);
        Instant monthAgo = today.minusSeconds(30L * 86400);

        BigDecimal todayEarn = completed.stream().filter(t -> t.getCompletedAt() != null && t.getCompletedAt().isAfter(today))
                .map(this::tripNetOrGross).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal weekEarn = completed.stream().filter(t -> t.getCompletedAt() != null && t.getCompletedAt().isAfter(weekAgo))
                .map(this::tripNetOrGross).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal monthEarn = completed.stream().filter(t -> t.getCompletedAt() != null && t.getCompletedAt().isAfter(monthAgo))
                .map(this::tripNetOrGross).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal pendingSettle = completed.stream().filter(t -> !t.isSettled())
                .map(this::tripNetOrGross).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal settledEarn = completed.stream().filter(MobilityTrip::isSettled)
                .map(this::tripNetOrGross).reduce(BigDecimal.ZERO, BigDecimal::add);

        return DriverEarningsSummaryDto.builder()
                .todayEarnings(todayEarn)
                .weekEarnings(weekEarn)
                .monthEarnings(monthEarn)
                .pendingSettlement(pendingSettle)
                .settledEarnings(settledEarn)
                .todayTrips((int) completed.stream().filter(t -> t.getCompletedAt() != null && t.getCompletedAt().isAfter(today)).count())
                .totalTrips(driver.getTotalTrips())
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public DriverRideOfferDto getPendingOffer(AppUser user) {
        MobilityDriver driver = requireDriver(user);
        return offerRepo.findPendingByDriver(driver.getId(), Instant.now()).map(offer -> {
            MobilityTrip trip = offer.getTrip();
            String passengerName = trip.getPassenger().getFullName() != null
                    ? trip.getPassenger().getFullName()
                    : "Passenger";
            return DriverRideOfferDto.builder()
                    .offerId(String.valueOf(offer.getId()))
                    .tripId(trip.getId())
                    .passengerName(passengerName.trim())
                    .pickupAddress(trip.getPickupAddress())
                    .destAddress(trip.getDestAddress())
                    .fareAmount(trip.getQuotedTotal())
                    .distanceKm(trip.getDistanceKm() != null ? trip.getDistanceKm().doubleValue() : 0)
                    .expiresAt(offer.getExpiresAt())
                    .build();
        }).orElse(null);
    }

    @Override
    public void respondToOffer(AppUser user, Long offerId, AcceptRejectOfferRequest req) {
        MobilityDriver driver = requireDriver(user);
        MobilityDriverOffer offer = offerRepo.findById(offerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Offer not found"));
        if (!offer.getDriver().getId().equals(driver.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Not your offer");
        }
        if (offer.getExpiresAt().isBefore(Instant.now())) {
            throw new ResponseStatusException(HttpStatus.GONE, "Offer has expired");
        }
        offer.setAccepted(req.getAccept());
        offerRepo.save(offer);

        if (Boolean.TRUE.equals(req.getAccept())) {
            MobilityTrip trip = offer.getTrip();
            trip.setDriver(driver);
            trip.setStatus(MobilityTripStatus.ASSIGNED);
            trip.setAssignedAt(Instant.now());
            tripRepo.save(trip);
            driver.setAvailability("BUSY");
            driverRepo.save(driver);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public MobilityTripDto getDriverActiveTrip(AppUser user) {
        MobilityDriver driver = requireDriver(user);
        return tripRepo.findActiveByDriver(driver.getId(), activeStatuses()).map(this::toDto).orElse(null);
    }

    @Override
    public MobilityTripDto updateTripStatus(AppUser user, Long tripId, String statusStr) {
        MobilityDriver driver = requireDriver(user);
        MobilityTrip trip = tripRepo.findById(tripId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Trip not found"));
        if (trip.getDriver() == null || !trip.getDriver().getId().equals(driver.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Not your trip");
        }
        MobilityTripStatus newStatus = MobilityTripStatus.valueOf(statusStr.toUpperCase());
        trip.setStatus(newStatus);
        switch (newStatus) {
            case ARRIVED     -> trip.setArrivedAt(Instant.now());
            case PICKED_UP   -> trip.setPickedUpAt(Instant.now());
            case COMPLETED   -> {
                trip.setCompletedAt(Instant.now());
                BigDecimal fare = trip.getQuotedTotal() != null ? trip.getQuotedTotal() : BigDecimal.ZERO;
                trip.setFinalFare(fare);
                if ("CASH".equalsIgnoreCase(trip.getPaymentMethod()) && !"PAID".equalsIgnoreCase(trip.getPaymentStatus())) {
                    BigDecimal cashFee = fare.multiply(new BigDecimal("0.10")).setScale(2, RoundingMode.HALF_UP);
                    trip.setPaymentStatus("PAID");
                    trip.setGateway("CASH");
                    trip.setPaidAt(Instant.now());
                    trip.setPlatformFee(cashFee);
                    trip.setDriverPayout(fare.subtract(cashFee).max(BigDecimal.ZERO));
                    // Passenger paid cash directly to driver, so the society does not owe an online driver payout.
                    trip.setSettled(true);
                    trip.setSettledAt(Instant.now());
                    trip.setReceiptNumber("MOB-RCP-" + trip.getTripRef());
                    if (eventPublisher != null && trip.getCommunity() != null
                            && cashFee.compareTo(BigDecimal.ZERO) > 0 && trip.getId() != null) {
                        eventPublisher.publishEvent(new com.manacommunity.api.cfbos.accounting.event.FinancialPostingEvent(
                                com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand.builder()
                                        .communityId(trip.getCommunity().getId())
                                        .sourceModule(com.manacommunity.api.cfbos.shared.enums.SourceModule.TRIPS)
                                        .sourceDocumentType("MOBILITY_CASH_TRIP_COMMISSION")
                                        .sourceDocumentId(trip.getId())
                                        .postingType(com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand.PostingType.PARTNER_COMMISSION_ACCRUED)
                                        .paymentChannel(com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand.PaymentChannel.PARTNER_RECEIVABLE)
                                        .baseAmount(cashFee)
                                        .entryDate(LocalDate.now())
                                        .narration("Cash trip " + trip.getTripRef() + " platform commission")
                                        .build()));
                    }
                } else if (trip.getDriverPayout() == null || trip.getDriverPayout().compareTo(BigDecimal.ZERO) == 0) {
                    BigDecimal fee = fare.multiply(new BigDecimal("0.10")).setScale(2, RoundingMode.HALF_UP);
                    trip.setPlatformFee(fee);
                    trip.setDriverPayout(fare.subtract(fee).max(BigDecimal.ZERO));
                }
                driver.setTotalTrips(driver.getTotalTrips() + 1);
                driver.setAvailability("ONLINE");
                driverRepo.save(driver);
            }
            default -> {}
        }
        return toDto(tripRepo.save(trip));
    }

    @Override
    @Transactional(readOnly = true)
    public boolean verifyPickupPin(AppUser user, Long tripId, String pin) {
        MobilityDriver driver = requireDriver(user);
        MobilityTrip trip = tripRepo.findById(tripId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Trip not found"));
        return pin != null && pin.equals(trip.getPickupPin());
    }

    // ── Carpool ───────────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public Page<MobilityCarpoolOfferDto> getCarpoolOffers(AppUser user, String destination, int page, int size) {
        Long communityId = user.getCommunity().getId();
        var pageable = PageRequest.of(page, Math.min(size, 50));
        Page<MobilityCarpoolOffer> offers = (destination == null || destination.isBlank())
                ? carpoolRepo.findByCommunityIdAndStatusOrderByDepartureTimeAsc(communityId, "ACTIVE", pageable)
                : carpoolRepo.findActive(communityId, destination.trim(), pageable);
        return offers.map(offer -> toCarpoolDto(offer, false));
    }

    @Override
    @Transactional(readOnly = true)
    public MobilityCarpoolOfferDto getCarpoolOffer(AppUser user, Long offerId) {
        MobilityCarpoolOffer offer = carpoolRepo.findById(offerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Offer not found"));
        if (!offer.isAllowCrossCommunity() && !offer.getCommunity().getId().equals(user.getCommunity().getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Ride is outside your community");
        }
        return toCarpoolDto(offer, canRevealRoute(user, offer));
    }

    @Override
    public void joinCarpoolOffer(AppUser user, Long offerId, JoinCarpoolRequest req) {
        MobilityCarpoolOffer offer = carpoolRepo.findByIdForUpdate(offerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Offer not found"));
        if (!offer.isAllowCrossCommunity() && !offer.getCommunity().getId().equals(user.getCommunity().getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Ride is outside your community");
        }
        if (offer.getDriverUser().getId().equals(user.getId())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "You cannot join your own journey offer");
        }
        if (req.getSeats() < 1 || req.getSeats() > 8) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Seats must be between 1 and 8");
        }
        if (offer.getAvailableSeats() < req.getSeats()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Not enough seats available");
        }
        boolean requiresConsent = offer.isParentConsentRequired() || "SCHOOL".equalsIgnoreCase(offer.getJourneyType());
        if (requiresConsent && (req.getGuardianName() == null || req.getGuardianName().isBlank()
                || req.getGuardianPhone() == null || req.getGuardianPhone().isBlank())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Guardian name and phone are required for school journey safeguarding");
        }
        MobilityCarpoolBooking existing = carpoolBookingRepo.findByOfferIdAndUserId(offerId, user.getId()).orElse(null);
        if (existing != null && "CONFIRMED".equals(existing.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "You have already joined this journey");
        }
        BigDecimal totalAmt = (offer.getPricePerSeat() != null ? offer.getPricePerSeat() : BigDecimal.ZERO)
                .multiply(BigDecimal.valueOf(req.getSeats())).setScale(2, RoundingMode.HALF_UP);
        String payStatus = (req.getPaymentMethod() != null && !"CASH".equalsIgnoreCase(req.getPaymentMethod())
                && totalAmt.compareTo(BigDecimal.ZERO) > 0) ? "PENDING" : "CASH";
        String consentStatus = requiresConsent ? "PENDING" : "NOT_REQUIRED";

        offer.setAvailableSeats((short) (offer.getAvailableSeats() - req.getSeats()));
        if (offer.getAvailableSeats() == 0) offer.setStatus("FULL");
        carpoolRepo.save(offer);
        if (existing != null) {
            existing.setSeats((short) req.getSeats());
            existing.setStatus("CONFIRMED");
            existing.setTotalAmount(totalAmt);
            existing.setPaymentStatus(payStatus);
            existing.setGuardianConsentStatus(consentStatus);
            existing.setGuardianName(req.getGuardianName());
            existing.setGuardianPhone(req.getGuardianPhone());
            carpoolBookingRepo.save(existing);
        } else {
            carpoolBookingRepo.save(MobilityCarpoolBooking.builder()
                    .offer(offer).user(user).seats((short) req.getSeats()).status("CONFIRMED")
                    .totalAmount(totalAmt).paymentStatus(payStatus)
                    .guardianConsentStatus(consentStatus)
                    .guardianName(req.getGuardianName()).guardianPhone(req.getGuardianPhone())
                    .build());
        }
        if (sqsMessagePublisher != null && sqsProperties != null && mobilityEventsSqsHandler != null) {
            var gjp = new com.manacommunity.api.mobility.sqs.MobilityEventsSqsHandler.GroupJoinPayload(
                    offerId, offer.getDriverUser().getId(),
                    user.getFullName(), offer.getJourneyType().toLowerCase());
            sqsMessagePublisher.publishAfterCommit(sqsProperties.getQueues().getMobilityEvents(),
                    "MOBILITY_GROUP_JOIN", gjp, () -> mobilityEventsSqsHandler.deliverGroupJoinPush(gjp));
        } else {
            expoPushService.sendToUser(offer.getDriverUser().getId(), "New passenger joined",
                    user.getFullName() + " joined your " + offer.getJourneyType().toLowerCase() + " journey.",
                    Map.of("type", "MOBILITY_GROUP_JOIN", "offerId", offerId), "default");
        }
    }

    @Override
    public void cancelCarpoolBooking(AppUser user, Long offerId) {
        MobilityCarpoolBooking booking = carpoolBookingRepo.findByOfferIdAndUserId(offerId, user.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Journey booking not found"));
        if (!"CONFIRMED".equals(booking.getStatus())) return;
        MobilityCarpoolOffer offer = carpoolRepo.findByIdForUpdate(offerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Offer not found"));
        booking.setStatus("CANCELLED");
        offer.setAvailableSeats((short) Math.min(offer.getTotalSeats(), offer.getAvailableSeats() + booking.getSeats()));
        if (offer.getStatus().equals("FULL")) offer.setStatus("ACTIVE");
        MobilityCarpoolBooking next = carpoolBookingRepo.findFirstByOfferIdAndStatusOrderByBookedAtAsc(offerId, "WAITLISTED").orElse(null);
        if (next != null && offer.getAvailableSeats() >= next.getSeats()) {
            next.setStatus("CONFIRMED");
            offer.setAvailableSeats((short) (offer.getAvailableSeats() - next.getSeats()));
            if (offer.getAvailableSeats() == 0) offer.setStatus("FULL");
            if (sqsMessagePublisher != null && sqsProperties != null && mobilityEventsSqsHandler != null) {
                var wpp = new com.manacommunity.api.mobility.sqs.MobilityEventsSqsHandler.WaitlistPromotedPayload(
                        offerId, next.getUser().getId(), offer.getOrigin(), offer.getJourneyType().toLowerCase());
                sqsMessagePublisher.publishAfterCommit(sqsProperties.getQueues().getMobilityEvents(),
                        "MOBILITY_WAITLIST_PROMOTED", wpp, () -> mobilityEventsSqsHandler.deliverWaitlistPromotedPush(wpp));
            } else {
                expoPushService.sendToUser(next.getUser().getId(), "Your shared journey is confirmed",
                        "A seat opened on the " + offer.getJourneyType().toLowerCase() + " journey from " + offer.getOrigin() + ".",
                        Map.of("type", "MOBILITY_WAITLIST_PROMOTED", "offerId", offerId), "default");
            }
            carpoolBookingRepo.save(next);
        }
        carpoolBookingRepo.save(booking);
        carpoolRepo.save(offer);
        if (sqsMessagePublisher != null && sqsProperties != null && mobilityEventsSqsHandler != null) {
            var glp = new com.manacommunity.api.mobility.sqs.MobilityEventsSqsHandler.GroupLeavePayload(
                    offerId, offer.getDriverUser().getId(), offer.getJourneyType().toLowerCase());
            sqsMessagePublisher.publishAfterCommit(sqsProperties.getQueues().getMobilityEvents(),
                    "MOBILITY_GROUP_LEAVE", glp, () -> mobilityEventsSqsHandler.deliverGroupLeavePush(glp));
        } else {
            expoPushService.sendToUser(offer.getDriverUser().getId(), "Passenger left the journey",
                    "A seat is available again on your " + offer.getJourneyType().toLowerCase() + " journey.",
                    Map.of("type", "MOBILITY_GROUP_LEAVE", "offerId", offerId), "default");
        }
    }

    @Override
    public void joinCarpoolWaitlist(AppUser user, Long offerId, JoinCarpoolRequest req) {
        if (req.getSeats() < 1 || req.getSeats() > 8) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Seats must be between 1 and 8");
        }
        MobilityCarpoolOffer offer = carpoolRepo.findById(offerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Offer not found"));
        if (!offer.getCommunity().getId().equals(user.getCommunity().getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Ride is outside your community");
        }
        MobilityCarpoolBooking existing = carpoolBookingRepo.findByOfferIdAndUserId(offerId, user.getId()).orElse(null);
        if (existing != null && "CONFIRMED".equals(existing.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "You have already joined this journey");
        }
        if (existing != null && "WAITLISTED".equals(existing.getStatus())) return;
        carpoolBookingRepo.save(MobilityCarpoolBooking.builder().offer(offer).user(user)
                .seats((short) req.getSeats()).status("WAITLISTED").build());
        if (sqsMessagePublisher != null && sqsProperties != null && mobilityEventsSqsHandler != null) {
            var wp = new com.manacommunity.api.mobility.sqs.MobilityEventsSqsHandler.WaitlistedPayload(offerId, user.getId());
            sqsMessagePublisher.publishAfterCommit(sqsProperties.getQueues().getMobilityEvents(),
                    "MOBILITY_WAITLISTED", wp, () -> mobilityEventsSqsHandler.deliverWaitlistedPush(wp));
        } else {
            expoPushService.sendToUser(user.getId(), "Added to journey waitlist",
                    "We'll notify you if a seat opens on this journey.",
                    Map.of("type", "MOBILITY_WAITLISTED", "offerId", offerId), "default");
        }
    }

    @Override
    public MobilityCarpoolOfferDto createCarpoolOffer(AppUser user, CreateCarpoolOfferRequest req) {
        String journeyType = req.getJourneyType() != null && !req.getJourneyType().isBlank() ? req.getJourneyType().toUpperCase() : (req.getAirportCode() != null ? "AIRPORT" : "GENERIC");
        String journeyDirection = req.getDirection() != null && !req.getDirection().isBlank() ? req.getDirection().toUpperCase() : req.getAirportDirection();
        if (!"AIRPORT".equals(journeyType) && (journeyDirection == null || (!"TO_HUB".equals(journeyDirection) && !"FROM_HUB".equals(journeyDirection)))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "direction must be TO_HUB or FROM_HUB");
        }
        Community community = communityRepo.findById(user.getCommunity().getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Community not found"));
        MobilityCarpoolOffer offer = carpoolRepo.save(MobilityCarpoolOffer.builder()
                .community(community)
                .driverUser(user)
                .origin(req.getOrigin())
                .destination(req.getDestination())
                .journeyType(journeyType)
                .journeyDirection(journeyDirection)
                .hubCode(req.getHubCode() != null ? req.getHubCode() : req.getAirportCode())
                .contextName(req.getContextName())
                .airportDirection(req.getAirportDirection())
                .airportCode(req.getAirportCode())
                .airportName(req.getAirportName())
                .flightNumber(req.getFlightNumber())
                .terminal(req.getTerminal())
                .luggageCapacity((short) req.getLuggageCapacity())
                .departureTime(Instant.parse(req.getDepartureTime()))
                .totalSeats((short) req.getTotalSeats())
                .availableSeats((short) req.getTotalSeats())
                .pricePerSeat(req.getPricePerSeat() != null ? req.getPricePerSeat() : BigDecimal.ZERO)
                .vehicleModel(req.getVehicleModel())
                .vehicleNumber(req.getVehicleNumber())
                .originLat(req.getOriginLat())
                .originLng(req.getOriginLng())
                .destLat(req.getDestLat())
                .destLng(req.getDestLng())
                .maxDetourKm(req.getMaxDetourKm() != null ? req.getMaxDetourKm() : 5.0)
                .allowCrossCommunity(Boolean.TRUE.equals(req.getAllowCrossCommunity()))
                .parentConsentRequired(req.getParentConsentRequired() != null
                        ? req.getParentConsentRequired()
                        : "SCHOOL".equalsIgnoreCase(journeyType))
                .status("ACTIVE")
                .build());
        return toCarpoolDto(offer, true);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<MobilityCarpoolOfferDto> getAirportRides(AppUser user, String airportCode, String direction, String area, String travelDate, int page, int size) {
        Instant from = null;
        Instant to = null;
        if (travelDate != null && !travelDate.isBlank()) {
            LocalDate date = LocalDate.parse(travelDate);
            from = date.atStartOfDay(ZoneId.of("Asia/Kolkata")).toInstant();
            to = date.plusDays(1).atStartOfDay(ZoneId.of("Asia/Kolkata")).toInstant();
        }
        return carpoolRepo.findAirportRides(user.getCommunity().getId(), airportCode, direction, area, from, to, 1, 0,
                        PageRequest.of(page, Math.min(size, 50)))
                .map(offer -> toCarpoolDto(offer, false));
    }

    @Override
    @Transactional(readOnly = true)
    public Page<MobilityCarpoolOfferDto> getMyAirportRides(AppUser user, int page, int size) {
        return carpoolRepo.findMyAirportRides(user.getId(), PageRequest.of(page, Math.min(size, 50)))
                .map(offer -> toCarpoolDto(offer, true));
    }

    @Override
    public AirportRideRequestDto createAirportRideRequest(AppUser user, CreateAirportRideRequest req) {
        Community community = communityRepo.findById(user.getCommunity().getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Community not found"));
        Instant travelAt;
        try {
            travelAt = Instant.parse(req.getTravelAt());
        } catch (Exception ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "travelAt must be ISO-8601");
        }
        MobilityAirportRideRequest request = airportRequestRepo.save(MobilityAirportRideRequest.builder()
                .community(community).requester(user).direction(req.getDirection().toUpperCase())
                .journeyType(req.getJourneyType() != null ? req.getJourneyType().toUpperCase() : "AIRPORT")
                .airportCode(req.getAirportCode().toUpperCase()).hubCode(req.getHubCode() != null ? req.getHubCode() : req.getAirportCode().toUpperCase())
                .contextName(req.getContextName()).area(req.getArea().trim())
                .travelAt(travelAt).timeWindowMinutes(req.getTimeWindowMinutes())
                .seats((short) req.getSeats()).luggageCount((short) req.getLuggageCount())
                .flightNumber(req.getFlightNumber()).terminal(req.getTerminal()).status("OPEN").build());
        return toAirportRequestDto(request);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<AirportRideRequestDto> getMyAirportRideRequests(AppUser user, int page, int size) {
        return airportRequestRepo.findByRequesterIdOrderByCreatedAtDesc(user.getId(), PageRequest.of(page, Math.min(size, 50)))
                .map(this::toAirportRequestDto);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<MobilityCarpoolOfferDto> getAirportRideMatches(AppUser user, Long requestId, int page, int size) {
        MobilityAirportRideRequest request = airportRequestRepo.findByIdAndRequesterId(requestId, user.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Travel request not found"));
        long windowMillis = request.getTimeWindowMinutes() * 60_000L;
        Instant from = request.getTravelAt().minusMillis(windowMillis);
        Instant to = request.getTravelAt().plusMillis(windowMillis);
        return carpoolRepo.findAirportRides(user.getCommunity().getId(), request.getAirportCode(), request.getDirection(), request.getArea(), from, to, request.getSeats(), request.getLuggageCount(), PageRequest.of(page, Math.min(size, 50))).map(this::toCarpoolDto);
    }

    @Override
    @Transactional(readOnly = true)
    public List<JourneyTypeConfigDto> getJourneyTypeConfigs() {
        return List.of(
                JourneyTypeConfigDto.builder().code("OFFICE").label("Office commute").description("Fixed routes for employees").icon("business").hubExamples(List.of("HITEC_CITY", "GACHIBOWLI")).build(),
                JourneyTypeConfigDto.builder().code("SCHOOL").label("School & college").description("Verified student and staff transport").icon("school").hubExamples(List.of("DPS", "NALSAR")).build(),
                JourneyTypeConfigDto.builder().code("EVENT").label("Family & events").description("Weddings, reunions and community functions").icon("people").hubExamples(List.of("WEDDING", "REUNION")).build(),
                JourneyTypeConfigDto.builder().code("SPORTS").label("Sports & tournaments").description("Shared travel to stadiums and venues").icon("trophy").hubExamples(List.of("RGI_STADIUM", "GACHIBOWLI_STADIUM")).build(),
                JourneyTypeConfigDto.builder().code("RAILWAY").label("Railway stations").description("Arrival and departure transfers").icon("train").hubExamples(List.of("SC", "KCG", "HYB")).build(),
                JourneyTypeConfigDto.builder().code("BUS_TERMINAL").label("Bus terminals").description("Intercity bus transfers").icon("bus").hubExamples(List.of("MGBS", "JBS")).build(),
                JourneyTypeConfigDto.builder().code("AIRPORT").label("Airport rides").description("Flight and luggage-aware airport trips").icon("airplane").hubExamples(List.of("HYD", "BLR", "DEL", "BOM")).build()
        );
    }

    @Override
    @Transactional(readOnly = true)
    public Page<MobilityCarpoolOfferDto> searchJourneyOffers(AppUser user, String journeyType, String hubCode, String direction, String area,
                                                              String travelAt, int timeWindowMinutes, int seats,
                                                              int luggageCount, int page, int size) {
        return searchJourneyOffers(user, journeyType, hubCode, direction, area, travelAt,
                timeWindowMinutes, seats, luggageCount, null, null, null, null, null, false, page, size);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<MobilityCarpoolOfferDto> searchJourneyOffers(AppUser user, String journeyType, String hubCode, String direction, String area,
                                                              String travelAt, int timeWindowMinutes, int seats,
                                                              int luggageCount, Double pickupLat, Double pickupLng,
                                                              Double destLat, Double destLng, Double maxDetourKm,
                                                              boolean allowCrossCommunity, int page, int size) {
        Instant from = null;
        Instant to = null;
        if (travelAt != null && !travelAt.isBlank()) {
            Instant requested;
            try {
                requested = Instant.parse(travelAt);
            } catch (Exception ex) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "travelAt must be ISO-8601");
            }
            long window = Math.max(15, Math.min(timeWindowMinutes, 180)) * 60_000L;
            from = requested.minusMillis(window);
            to = requested.plusMillis(window);
        }
        if (journeyType == null || hubCode == null || journeyType.isBlank() || hubCode.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "journeyType and hubCode are required");
        }
        String normalizedDirection = direction == null || direction.isBlank() ? null : direction.toUpperCase();
        if (normalizedDirection != null && !"TO_HUB".equals(normalizedDirection) && !"FROM_HUB".equals(normalizedDirection)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "direction must be TO_HUB or FROM_HUB");
        }
        Page<MobilityCarpoolOffer> raw = carpoolRepo.findJourneyOffersWithScope(
                user.getCommunity().getId(), allowCrossCommunity,
                journeyType.toUpperCase(), hubCode.toUpperCase(), normalizedDirection, area,
                from, to, Math.max(1, seats), Math.max(0, luggageCount),
                PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 50))));

        double effectiveMaxDetour = maxDetourKm != null ? maxDetourKm : 5.0;
        if (pickupLat == null && pickupLng == null && destLat == null && destLng == null) {
            return raw.map(offer -> toCarpoolDto(offer, false));
        }
        List<MobilityCarpoolOfferDto> ranked = raw.getContent().stream()
                .map(offer -> {
                    MobilityCarpoolOfferDto dto = toCarpoolDto(offer, false);
                    Double detour = computeRouteDetourKm(offer, pickupLat, pickupLng, destLat, destLng);
                    dto.setRouteDetourKm(detour);
                    return dto;
                })
                .filter(dto -> dto.getRouteDetourKm() == null
                        || dto.getRouteDetourKm() <= Math.min(effectiveMaxDetour, dto.getMaxDetourKm() != null ? dto.getMaxDetourKm() : effectiveMaxDetour))
                .sorted(java.util.Comparator.comparing(
                        dto -> dto.getRouteDetourKm() != null ? dto.getRouteDetourKm() : 999.0))
                .toList();
        return new org.springframework.data.domain.PageImpl<>(ranked, raw.getPageable(), ranked.size());
    }

    @Override
    public AirportRideRequestDto createJourneyRequest(AppUser user, CreateJourneyRequest req) {
        boolean supported = getJourneyTypeConfigs().stream().anyMatch(c -> c.getCode().equalsIgnoreCase(req.getJourneyType()));
        if (!supported) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported journey type");
        if (!"TO_HUB".equalsIgnoreCase(req.getDirection()) && !"FROM_HUB".equalsIgnoreCase(req.getDirection())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "direction must be TO_HUB or FROM_HUB");
        }
        Instant travelAt;
        try { travelAt = Instant.parse(req.getTravelAt()); }
        catch (Exception ex) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "travelAt must be ISO-8601"); }
        String jType = req.getJourneyType().toUpperCase();
        boolean parentConsent = req.getParentConsentRequired() != null
                ? req.getParentConsentRequired()
                : "SCHOOL".equals(jType);
        if (parentConsent && (req.getGuardianName() == null || req.getGuardianName().isBlank()
                || req.getGuardianPhone() == null || req.getGuardianPhone().isBlank())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Guardian name and phone are required for school travel safeguarding");
        }
        Community community = communityRepo.findById(user.getCommunity().getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Community not found"));
        MobilityAirportRideRequest request = airportRequestRepo.save(MobilityAirportRideRequest.builder()
                .community(community).requester(user).journeyType(jType)
                .direction(req.getDirection().toUpperCase()).hubCode(req.getHubCode().toUpperCase())
                .contextName(req.getContextName()).area(req.getArea().trim()).travelAt(travelAt)
                .timeWindowMinutes(req.getTimeWindowMinutes()).seats((short) req.getSeats()).luggageCount((short) req.getLuggageCount())
                .pickupLat(req.getPickupLat()).pickupLng(req.getPickupLng())
                .destLat(req.getDestLat()).destLng(req.getDestLng())
                .maxDetourKm(req.getMaxDetourKm() != null ? req.getMaxDetourKm() : 5.0)
                .allowCrossCommunity(Boolean.TRUE.equals(req.getAllowCrossCommunity()))
                .autoReserve(Boolean.TRUE.equals(req.getAutoReserve()))
                .parentConsentRequired(parentConsent)
                .guardianName(req.getGuardianName())
                .guardianPhone(req.getGuardianPhone())
                .guardianConsentStatus(parentConsent ? "PENDING" : "NOT_REQUIRED")
                .status("OPEN").build());
        return toAirportRequestDto(request);
    }

    @Override
    public AirportRideRequestDto approveRequestGuardianConsent(AppUser guardian, Long requestId, boolean approved) {
        MobilityAirportRideRequest request = airportRequestRepo.findById(requestId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Journey request not found"));
        if (!request.getCommunity().getId().equals(guardian.getCommunity().getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Request is outside your community");
        }
        request.setGuardianConsentStatus(approved ? "APPROVED" : "REJECTED");
        request.setGuardianConsentedAt(Instant.now());
        request.setGuardianApprovedBy(guardian.getId());
        if (!approved) {
            request.setStatus("CANCELLED");
        }
        return toAirportRequestDto(airportRequestRepo.save(request));
    }

    @Override
    public JourneyBookingDto approveBookingGuardianConsent(AppUser guardian, Long bookingId, boolean approved) {
        MobilityCarpoolBooking booking = carpoolBookingRepo.findById(bookingId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Journey booking not found"));
        if (!booking.getOffer().getCommunity().getId().equals(guardian.getCommunity().getId())
                && !booking.getUser().getId().equals(guardian.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Booking is outside your community");
        }
        booking.setGuardianConsentStatus(approved ? "APPROVED" : "REJECTED");
        booking.setGuardianConsentedAt(Instant.now());
        if (!approved) {
            booking.setStatus("CANCELLED");
        }
        return toJourneyBookingDto(carpoolBookingRepo.save(booking),
                booking.getOffer().getDriverUser().getId().equals(guardian.getId()));
    }

    @Override
    @Transactional(readOnly = true)
    public Page<AirportRideRequestDto> getMyJourneyRequests(AppUser user, int page, int size) {
        return airportRequestRepo.findByRequesterIdOrderByCreatedAtDesc(user.getId(), PageRequest.of(Math.max(0, page), Math.min(size, 50)))
                .map(this::toAirportRequestDto);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<MobilityCarpoolOfferDto> getJourneyMatches(AppUser user, Long requestId, int page, int size) {
        MobilityAirportRideRequest request = airportRequestRepo.findByIdAndRequesterId(requestId, user.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Journey request not found"));
        if (request.getHubCode() == null || request.getJourneyType() == null) {
            return Page.empty(PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 50))));
        }
        long windowMillis = Math.max(15, Math.min(request.getTimeWindowMinutes(), 180)) * 60_000L;
        Page<MobilityCarpoolOffer> raw = carpoolRepo.findJourneyOffersWithScope(
                user.getCommunity().getId(), request.isAllowCrossCommunity(),
                request.getJourneyType(), request.getHubCode(), request.getDirection(),
                request.getArea(), request.getTravelAt().minusMillis(windowMillis),
                request.getTravelAt().plusMillis(windowMillis), request.getSeats(), request.getLuggageCount(),
                PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 50))));
        double maxDetour = request.getMaxDetourKm() != null ? request.getMaxDetourKm() : 5.0;
        List<MobilityCarpoolOfferDto> ranked = raw.getContent().stream()
                .map(offer -> {
                    MobilityCarpoolOfferDto dto = toCarpoolDto(offer, false);
                    dto.setRouteDetourKm(computeRouteDetourKm(offer,
                            request.getPickupLat(), request.getPickupLng(),
                            request.getDestLat(), request.getDestLng()));
                    return dto;
                })
                .filter(dto -> dto.getRouteDetourKm() == null
                        || dto.getRouteDetourKm() <= Math.min(maxDetour, dto.getMaxDetourKm() != null ? dto.getMaxDetourKm() : maxDetour))
                .sorted(java.util.Comparator.comparing(
                        dto -> dto.getRouteDetourKm() != null ? dto.getRouteDetourKm() : 999.0))
                .toList();
        return new org.springframework.data.domain.PageImpl<>(ranked, raw.getPageable(), ranked.size());
    }

    @Override
    @Transactional(readOnly = true)
    public List<JourneySlotDto> getJourneySlots(AppUser user, String journeyType, String hubCode) {
        List<MobilityJourneySlot> slots;
        if (journeyType != null && !journeyType.isBlank() && hubCode != null && !hubCode.isBlank()) {
            slots = journeySlotRepo.findByCommunityIdAndStatusAndJourneyTypeAndHubCodeOrderByDepartureTimeAsc(
                    user.getCommunity().getId(), "ACTIVE", journeyType.toUpperCase(), hubCode.toUpperCase());
        } else {
            slots = journeySlotRepo.findByCommunityIdAndStatusOrderByDepartureTimeAsc(user.getCommunity().getId(), "ACTIVE");
        }
        return slots.stream().map(this::toJourneySlotDto).toList();
    }

    @Override
    public JourneySlotDto createJourneySlot(AppUser user, CreateJourneySlotRequest req) {
        boolean supported = getJourneyTypeConfigs().stream().anyMatch(c -> c.getCode().equalsIgnoreCase(req.getJourneyType()));
        if (!supported) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported journey type");
        if (!"TO_HUB".equalsIgnoreCase(req.getDirection()) && !"FROM_HUB".equalsIgnoreCase(req.getDirection())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "direction must be TO_HUB or FROM_HUB");
        }
        LocalTime departure;
        try { departure = LocalTime.parse(req.getDepartureTime()); }
        catch (Exception ex) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "departureTime must be HH:mm or HH:mm:ss"); }
        MobilityJourneySlot slot = journeySlotRepo.save(MobilityJourneySlot.builder()
                .community(user.getCommunity()).createdBy(user).journeyType(req.getJourneyType().toUpperCase())
                .direction(req.getDirection().toUpperCase()).hubCode(req.getHubCode().toUpperCase())
                .origin(req.getOrigin().trim()).destination(req.getDestination().trim()).departureTime(departure)
                .daysOfWeek(req.getDaysOfWeek().trim().toUpperCase()).seatCapacity((short) req.getSeatCapacity())
                .luggageCapacity((short) req.getLuggageCapacity()).pricePerSeat(req.getPricePerSeat() == null ? BigDecimal.ZERO : req.getPricePerSeat())
                .originLat(req.getOriginLat()).originLng(req.getOriginLng())
                .destLat(req.getDestLat()).destLng(req.getDestLng())
                .maxDetourKm(req.getMaxDetourKm() != null ? req.getMaxDetourKm() : 5.0)
                .allowCrossCommunity(Boolean.TRUE.equals(req.getAllowCrossCommunity()))
                .autoGenerate(req.getAutoGenerate() == null || Boolean.TRUE.equals(req.getAutoGenerate()))
                .status("ACTIVE").build());
        return toJourneySlotDto(slot);
    }

    @Override
    public JourneySlotDto updateJourneySlotStatus(AppUser user, Long slotId, String status) {
        MobilityJourneySlot slot = journeySlotRepo.findById(slotId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Journey slot not found"));
        if (!slot.getCommunity().getId().equals(user.getCommunity().getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Slot is outside your community");
        }
        String normalized = status == null ? "" : status.toUpperCase();
        if (!List.of("ACTIVE", "PAUSED").contains(normalized)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "status must be ACTIVE or PAUSED");
        }
        slot.setStatus(normalized);
        return toJourneySlotDto(journeySlotRepo.save(slot));
    }

    @Override
    @Transactional(readOnly = true)
    public Page<JourneyMatchProposalDto> getJourneyProposals(AppUser user, int page, int size) {
        return journeyMatchRepo.findByRequesterIdOrderByCreatedAtDesc(user.getId(),
                        PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 50))))
                .map(this::toJourneyMatchProposalDto);
    }

    @Override
    public void respondToJourneyProposal(AppUser user, Long proposalId, boolean accept) {
        MobilityJourneyMatch proposal = journeyMatchRepo.findByIdAndRequesterId(proposalId, user.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Journey proposal not found"));
        if (!"PROPOSED".equals(proposal.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Journey proposal already answered");
        }
        proposal.setRespondedAt(Instant.now());
        if (accept) {
            MobilityAirportRideRequest req = proposal.getRequest();
            if (req.isParentConsentRequired() && !"APPROVED".equalsIgnoreCase(req.getGuardianConsentStatus())) {
                throw new ResponseStatusException(HttpStatus.PRECONDITION_REQUIRED,
                        "Guardian consent approval is required before confirming this school journey");
            }
            JoinCarpoolRequest join = new JoinCarpoolRequest();
            join.setSeats(req.getSeats());
            join.setGuardianName(req.getGuardianName());
            join.setGuardianPhone(req.getGuardianPhone());
            joinCarpoolOffer(user, proposal.getOffer().getId(), join);
            if ("APPROVED".equalsIgnoreCase(req.getGuardianConsentStatus())) {
                carpoolBookingRepo.findByOfferIdAndUserId(proposal.getOffer().getId(), user.getId())
                        .ifPresent(b -> {
                            b.setGuardianConsentStatus("APPROVED");
                            b.setGuardianConsentedAt(req.getGuardianConsentedAt());
                            carpoolBookingRepo.save(b);
                        });
            }
            proposal.setStatus("ACCEPTED");
        } else {
            proposal.setStatus("DECLINED");
        }
        journeyMatchRepo.save(proposal);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<JourneyBookingDto> getMyJourneyBookings(AppUser user, int page, int size) {
        return carpoolBookingRepo.findByUserIdOrderByBookedAtDesc(user.getId(),
                        PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 50))))
                .map(booking -> toJourneyBookingDto(booking, booking.getOffer().getDriverUser().getId().equals(user.getId())));
    }

    @Override
    @Transactional(readOnly = true)
    public Page<MobilityCarpoolOfferDto> getMyJourneyOffers(AppUser user, int page, int size) {
        return carpoolRepo.findByDriverUserIdOrderByDepartureTimeDesc(user.getId(),
                        PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 50))))
                .map(offer -> toCarpoolDto(offer, true));
    }

    @Override
    @Transactional(readOnly = true)
    public List<JourneyBookingDto> getJourneyPassengers(AppUser user, Long offerId) {
        MobilityCarpoolOffer offer = carpoolRepo.findById(offerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Offer not found"));
        if (!offer.getDriverUser().getId().equals(user.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the offer owner can view passengers");
        }
        return carpoolBookingRepo.findByOfferIdAndStatusOrderByBookedAtAsc(offerId, "CONFIRMED")
                .stream().map(booking -> toJourneyBookingDto(booking, true)).toList();
    }

    @Override
    public void cancelJourneyOffer(AppUser user, Long offerId) {
        MobilityCarpoolOffer offer = carpoolRepo.findByIdForUpdate(offerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Offer not found"));
        if (!offer.getDriverUser().getId().equals(user.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the offer owner can cancel it");
        }
        if ("CANCELLED".equals(offer.getStatus()) || "COMPLETED".equals(offer.getStatus())) return;
        offer.setStatus("CANCELLED");
        carpoolRepo.save(offer);
        carpoolBookingRepo.findByOfferIdAndStatusOrderByBookedAtAsc(offerId, "CONFIRMED").forEach(booking -> {
            booking.setStatus("CANCELLED");
            carpoolBookingRepo.save(booking);
            if (sqsMessagePublisher != null && sqsProperties != null && mobilityEventsSqsHandler != null) {
                var gcp = new com.manacommunity.api.mobility.sqs.MobilityEventsSqsHandler.GroupCancelledPayload(offerId, booking.getUser().getId());
                sqsMessagePublisher.publishAfterCommit(sqsProperties.getQueues().getMobilityEvents(),
                        "MOBILITY_GROUP_CANCELLED", gcp, () -> mobilityEventsSqsHandler.deliverGroupCancelledPush(gcp));
            } else {
                expoPushService.sendToUser(booking.getUser().getId(), "Journey cancelled",
                        "The driver cancelled your shared journey offer.",
                        Map.of("type", "MOBILITY_GROUP_CANCELLED", "offerId", offerId), "default");
            }
        });
        carpoolBookingRepo.findByOfferIdAndStatusOrderByBookedAtAsc(offerId, "WAITLISTED").forEach(booking -> {
            booking.setStatus("CANCELLED");
            carpoolBookingRepo.save(booking);
        });
    }

    @Override
    public void cancelJourneyRequest(AppUser user, Long requestId) {
        MobilityAirportRideRequest request = airportRequestRepo.findByIdAndRequesterId(requestId, user.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Journey request not found"));
        if (!"OPEN".equals(request.getStatus())) return;
        request.setStatus("CANCELLED");
        airportRequestRepo.save(request);
        journeyMatchRepo.findByRequesterIdOrderByCreatedAtDesc(user.getId(), PageRequest.of(0, 100))
                .getContent().stream().filter(match -> match.getRequest().getId().equals(requestId) && "PROPOSED".equals(match.getStatus()))
                .forEach(match -> { match.setStatus("DECLINED"); match.setRespondedAt(Instant.now()); journeyMatchRepo.save(match); });
    }

    // ── Ops ───────────────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public Page<PendingDocumentReviewDto> getPendingDocuments(int page, int size) {
        return docRepo.findByStatus(MobilityDocumentStatus.PENDING, PageRequest.of(page, Math.min(size, 50)))
                .map(doc -> PendingDocumentReviewDto.builder()
                        .documentId(doc.getId())
                        .driverId(doc.getDriver().getId())
                        .driverName(driverDisplayName(doc.getDriver()))
                        .docType(doc.getDocType().name())
                        .fileUrl(doc.getFileUrl())
                        .uploadedAt(doc.getUploadedAt())
                        .build());
    }

    @Override
    public void reviewDocument(AppUser reviewer, Long driverId, Long documentId, ReviewDocumentRequest req) {
        MobilityDriverDocument doc = docRepo.findById(documentId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Document not found"));
        if (!doc.getDriver().getId().equals(driverId)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Document does not belong to driver");
        }
        doc.setStatus(req.getApproved() ? MobilityDocumentStatus.APPROVED : MobilityDocumentStatus.REJECTED);
        doc.setRejectReason(req.getRejectReason());
        doc.setReviewedBy(reviewer);
        doc.setReviewedAt(Instant.now());
        docRepo.save(doc);

        // Promote driver to APPROVED if all docs are approved
        MobilityDriver driver = doc.getDriver();
        List<MobilityDriverDocument> allDocs = docRepo.findByDriverId(driver.getId());
        boolean allApproved = !allDocs.isEmpty()
                && allDocs.stream().allMatch(d -> d.getStatus() == MobilityDocumentStatus.APPROVED);
        if (allApproved && driver.getStatus() == MobilityDriverStatus.UNDER_REVIEW) {
            driver.setStatus(MobilityDriverStatus.APPROVED);
            driverRepo.save(driver);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public Page<MobilityTripDto> getActiveTripsOps(int page, int size) {
        return tripRepo.findByStatusInOrderByRequestedAtDesc(activeStatuses(), PageRequest.of(Math.max(0, page), Math.min(size, 100))).map(this::toDto);
    }

    @Override
    public void suspendDriver(AppUser ops, Long driverId, String reason) {
        MobilityDriver driver = driverRepo.findById(driverId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Driver not found"));
        driver.setStatus(MobilityDriverStatus.SUSPENDED);
        driver.setAvailability("OFFLINE");
        driverRepo.save(driver);
    }

    @Override
    public void reinstateDriver(AppUser ops, Long driverId) {
        MobilityDriver driver = driverRepo.findById(driverId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Driver not found"));
        driver.setStatus(MobilityDriverStatus.APPROVED);
        driverRepo.save(driver);
    }

    @Override
    @Transactional(readOnly = true)
    public List<MobilityServiceZoneDto> getAllServiceZonesOps(AppUser ops) {
        if (ops.getCommunity() == null || ops.getCommunity().getId() == null) {
            return List.of();
        }
        return serviceZoneRepo.findByCommunityIdOrderByNameAsc(ops.getCommunity().getId())
                .stream().map(this::toServiceZoneDto).toList();
    }

    @Override
    public MobilityServiceZoneDto createServiceZone(AppUser ops, ServiceZoneRequest req) {
        Community community = requireCommunity(ops);
        MobilityServiceZone zone = serviceZoneRepo.save(MobilityServiceZone.builder()
                .community(community)
                .name(req.getName().trim())
                .centerLat(req.getCenterLat())
                .centerLng(req.getCenterLng())
                .radiusKm(req.getRadiusKm())
                .active(req.getActive() == null || Boolean.TRUE.equals(req.getActive()))
                .build());
        return toServiceZoneDto(zone);
    }

    @Override
    public MobilityServiceZoneDto updateServiceZone(AppUser ops, Long zoneId, ServiceZoneRequest req) {
        MobilityServiceZone zone = findZoneInOpsCommunity(ops, zoneId);
        zone.setName(req.getName().trim());
        zone.setCenterLat(req.getCenterLat());
        zone.setCenterLng(req.getCenterLng());
        zone.setRadiusKm(req.getRadiusKm());
        if (req.getActive() != null) {
            zone.setActive(req.getActive());
        }
        return toServiceZoneDto(serviceZoneRepo.save(zone));
    }

    @Override
    public MobilityServiceZoneDto updateServiceZoneStatus(AppUser ops, Long zoneId, boolean active) {
        MobilityServiceZone zone = findZoneInOpsCommunity(ops, zoneId);
        zone.setActive(active);
        return toServiceZoneDto(serviceZoneRepo.save(zone));
    }

    @Override
    public MobilityDriverDto opsAssignDriverServiceZone(AppUser ops, Long driverId, Long serviceZoneId) {
        MobilityDriver driver = driverRepo.findById(driverId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Driver not found"));
        MobilityServiceZone zone = serviceZoneId != null ? findZoneInOpsCommunity(ops, serviceZoneId) : null;
        driver.setServiceZone(zone);
        return toDriverDto(driverRepo.save(driver));
    }

    @Override
    @Transactional(readOnly = true)
    public MobilityOpsAnalyticsDto getOpsAnalytics(AppUser ops) {
        Long communityId = ops.getCommunity() != null ? ops.getCommunity().getId() : null;
        List<MobilityTrip> trips = communityId != null
                ? tripRepo.findByCommunityId(communityId)
                : tripRepo.findAll();

        long totalTrips = trips.size();
        long completedTrips = trips.stream().filter(t -> t.getStatus() == MobilityTripStatus.COMPLETED).count();
        long cancelledTrips = trips.stream().filter(t -> t.getStatus() == MobilityTripStatus.CANCELLED).count();
        long activeTrips = trips.stream().filter(t -> activeStatuses().contains(t.getStatus())).count();
        double cancelRate = totalTrips > 0 ? Math.round((cancelledTrips * 10000.0) / totalTrips) / 100.0 : 0.0;

        BigDecimal grossRevenue = BigDecimal.ZERO;
        BigDecimal cashRevenue = BigDecimal.ZERO;
        BigDecimal onlineRevenue = BigDecimal.ZERO;
        BigDecimal platformFeeTotal = BigDecimal.ZERO;
        BigDecimal pendingSettlement = BigDecimal.ZERO;
        BigDecimal settledTotal = BigDecimal.ZERO;
        BigDecimal refundedTotal = BigDecimal.ZERO;
        long slaMet = 0;

        for (MobilityTrip t : trips) {
            if (t.getRefundAmount() != null) {
                refundedTotal = refundedTotal.add(t.getRefundAmount());
            }
            if (t.getStatus() == MobilityTripStatus.COMPLETED) {
                BigDecimal fare = t.getFinalFare() != null ? t.getFinalFare() : t.getQuotedTotal();
                if (fare == null) fare = BigDecimal.ZERO;
                grossRevenue = grossRevenue.add(fare);
                if ("CASH".equalsIgnoreCase(t.getPaymentMethod())) {
                    cashRevenue = cashRevenue.add(fare);
                } else {
                    onlineRevenue = onlineRevenue.add(fare);
                }
                if (t.getPlatformFee() != null) platformFeeTotal = platformFeeTotal.add(t.getPlatformFee());
                BigDecimal net = tripNetOrGross(t);
                if (t.isSettled()) settledTotal = settledTotal.add(net);
                else pendingSettlement = pendingSettlement.add(net);

                if (t.getCompletedAt() != null && t.getRequestedAt() != null
                        && java.time.Duration.between(t.getRequestedAt(), t.getCompletedAt()).toMinutes() <= 45) {
                    slaMet++;
                }
            }
        }
        double slaPct = completedTrips > 0 ? Math.round((slaMet * 10000.0) / completedTrips) / 100.0 : 100.0;

        List<MobilityDriver> drivers = driverRepo.findAll().stream()
                .filter(d -> communityId == null || (d.getUser() != null && d.getUser().getCommunity() != null
                        && communityId.equals(d.getUser().getCommunity().getId())))
                .toList();
        long approvedDrivers = drivers.stream().filter(d -> d.getStatus() == MobilityDriverStatus.APPROVED).count();
        long onlineDrivers = drivers.stream()
                .filter(d -> d.getStatus() == MobilityDriverStatus.APPROVED && "ONLINE".equalsIgnoreCase(d.getAvailability()))
                .count();
        double avgRating = drivers.isEmpty() ? 0.0
                : Math.round(drivers.stream()
                        .mapToDouble(d -> d.getAvgRating() != null ? d.getAvgRating().doubleValue() : 0.0)
                        .average().orElse(0.0) * 100.0) / 100.0;

        List<MobilityCarpoolOffer> offers = communityId != null
                ? carpoolRepo.findByCommunityId(communityId)
                : carpoolRepo.findAll();
        long activeOffers = offers.stream().filter(o -> "ACTIVE".equals(o.getStatus()) || "FULL".equals(o.getStatus())).count();
        long totalSeats = offers.stream().mapToLong(MobilityCarpoolOffer::getTotalSeats).sum();
        long bookedSeats = offers.stream().mapToLong(o -> Math.max(0, o.getTotalSeats() - o.getAvailableSeats())).sum();
        double utilPct = totalSeats > 0 ? Math.round((bookedSeats * 10000.0) / totalSeats) / 100.0 : 0.0;

        return MobilityOpsAnalyticsDto.builder()
                .totalTrips(totalTrips)
                .activeTrips(activeTrips)
                .completedTrips(completedTrips)
                .cancelledTrips(cancelledTrips)
                .cancellationRatePercent(cancelRate)
                .grossRevenue(grossRevenue)
                .cashRevenue(cashRevenue)
                .onlineRevenue(onlineRevenue)
                .platformFeeTotal(platformFeeTotal)
                .pendingSettlementTotal(pendingSettlement)
                .settledTotal(settledTotal)
                .refundedTotal(refundedTotal)
                .totalDrivers(drivers.size())
                .approvedDrivers(approvedDrivers)
                .onlineDrivers(onlineDrivers)
                .avgDriverRating(avgRating)
                .completedWithinSlaPercent(slaPct)
                .activeCarpoolOffers(activeOffers)
                .carpoolSeatsTotal(totalSeats)
                .carpoolSeatsBooked(bookedSeats)
                .carpoolUtilizationPercent(utilPct)
                .build();
    }

    @Override
    public BigDecimal settleDriverEarnings(AppUser ops, Long driverId) {
        MobilityDriver driver = driverRepo.findById(driverId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Driver not found"));
        List<MobilityTrip> unsettled = tripRepo.findByDriverIdOrderByRequestedAtDesc(driver.getId()).stream()
                .filter(t -> t.getStatus() == MobilityTripStatus.COMPLETED && !t.isSettled())
                .toList();
        Instant now = Instant.now();
        BigDecimal totalSettled = BigDecimal.ZERO;
        for (MobilityTrip t : unsettled) {
            BigDecimal net = tripNetOrGross(t);
            t.setSettled(true);
            t.setSettledAt(now);
            if (t.getDriverPayout() == null || t.getDriverPayout().compareTo(BigDecimal.ZERO) == 0) {
                t.setDriverPayout(net);
            }
            tripRepo.save(t);
            totalSettled = totalSettled.add(net);
        }
        return totalSettled;
    }

    // ── Dispatch (zone-preferred nearest-driver) ─────────────────

    private void dispatchToNearestDriver(MobilityTrip trip) {
        List<MobilityDriver> online = driverRepo.findOnlineApprovedDrivers();
        if (online.isEmpty()) {
            trip.setStatus(MobilityTripStatus.NO_DRIVER_FOUND);
            return;
        }
        if (trip.getServiceZone() != null) {
            Long zoneId = trip.getServiceZone().getId();
            List<MobilityDriver> zoneDrivers = online.stream()
                    .filter(d -> d.getServiceZone() == null || zoneId.equals(d.getServiceZone().getId()))
                    .toList();
            if (!zoneDrivers.isEmpty()) {
                online = zoneDrivers;
            }
        }

        // Fast path: consult Redis GEO index for nearest online driver
        MobilityDriver best = null;
        if (locationCacheService != null) {
            List<Long> geoNearestIds = locationCacheService.findNearestDriverIds(
                    trip.getPickupLat(), trip.getPickupLng(), 25.0, 10);
            if (!geoNearestIds.isEmpty()) {
                Map<Long, MobilityDriver> onlineById = online.stream()
                        .collect(Collectors.toMap(MobilityDriver::getId, d -> d, (a, b) -> a));
                for (Long candidateId : geoNearestIds) {
                    MobilityDriver candidate = onlineById.get(candidateId);
                    if (candidate != null) {
                        best = candidate;
                        break;
                    }
                }
            }
        }

        // Fallback: in-memory distance scan using DB coordinates
        if (best == null) {
            best = online.stream()
                    .filter(d -> d.getCurrentLat() != null && d.getCurrentLng() != null)
                    .min((a, b) -> {
                        double da = matchingEngine.calculateDistanceKm(trip.getPickupLat(), trip.getPickupLng(), a.getCurrentLat(), a.getCurrentLng());
                        double db = matchingEngine.calculateDistanceKm(trip.getPickupLat(), trip.getPickupLng(), b.getCurrentLat(), b.getCurrentLng());
                        return Double.compare(da, db);
                    })
                    .orElse(online.get(0));  // fallback: first online driver if none have location
        }

        MobilityDriverOffer offer = MobilityDriverOffer.builder()
                .trip(trip)
                .driver(best)
                .expiresAt(Instant.now().plusSeconds(OFFER_TTL_SECONDS))
                .build();
        offerRepo.save(offer);
        best.setAvailability("OFFER_PENDING");
        driverRepo.save(best);
        if (locationCacheService != null) {
            locationCacheService.updateAvailabilityIndex(best.getId(), false, null, null);
        }
        if (sqsMessagePublisher != null && sqsProperties != null && best.getUser() != null) {
            var pushPayload = new com.manacommunity.api.mobility.sqs.MobilityEventsSqsHandler.DriverTripOfferPayload(
                    trip.getId(), trip.getTripRef(), best.getUser().getId(), trip.getPickupAddress());
            sqsMessagePublisher.publishAfterCommit(
                    sqsProperties.getQueues().getMobilityEvents(),
                    "DRIVER_TRIP_OFFER",
                    pushPayload,
                    mobilityEventsSqsHandler != null ? () -> mobilityEventsSqsHandler.deliverDriverOfferPush(pushPayload) : null
            );
        }
    }

    // ── Helpers ───────────────────────────────────────────────────

    private Community requireCommunity(AppUser user) {
        if (user.getCommunity() == null || user.getCommunity().getId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Community not found");
        }
        return communityRepo.findById(user.getCommunity().getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Community not found"));
    }

    private MobilityServiceZone findZoneInOpsCommunity(AppUser ops, Long zoneId) {
        MobilityServiceZone zone = serviceZoneRepo.findById(zoneId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Service zone not found"));
        if (ops.getCommunity() != null && ops.getCommunity().getId() != null
                && !zone.getCommunity().getId().equals(ops.getCommunity().getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Service zone belongs to another community");
        }
        return zone;
    }

    private MobilityServiceZone resolveZoneForCommunity(AppUser user, Long serviceZoneId) {
        if (serviceZoneId == null) return null;
        MobilityServiceZone zone = serviceZoneRepo.findById(serviceZoneId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Service zone not found"));
        if (user.getCommunity() == null || !zone.getCommunity().getId().equals(user.getCommunity().getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Service zone belongs to another community");
        }
        return zone;
    }

    private MobilityServiceZone resolveAndEnforceServiceZone(
            Long communityId, double pickupLat, double pickupLng, double destLat, double destLng) {
        List<MobilityServiceZone> activeZones = serviceZoneRepo.findByCommunityIdAndActiveTrueOrderByNameAsc(communityId);
        if (activeZones.isEmpty()) {
            return null;
        }
        MobilityServiceZone pickupZone = activeZones.stream()
                .filter(z -> matchingEngine.calculateDistanceKm(pickupLat, pickupLng, z.getCenterLat(), z.getCenterLng())
                        <= z.getRadiusKm().doubleValue())
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.BAD_REQUEST, "Pickup location is outside your community's active service zones"));

        boolean destCovered = activeZones.stream()
                .anyMatch(z -> matchingEngine.calculateDistanceKm(destLat, destLng, z.getCenterLat(), z.getCenterLng())
                        <= z.getRadiusKm().doubleValue());
        if (!destCovered) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Dropoff location is outside your community's active service zones");
        }
        return pickupZone;
    }

    private Double computeRouteDetourKm(MobilityCarpoolOffer offer, Double pickupLat, Double pickupLng, Double destLat, Double destLng) {
        double detour = 0.0;
        boolean calculated = false;
        if (pickupLat != null && pickupLng != null && offer.getOriginLat() != null && offer.getOriginLng() != null) {
            detour += matchingEngine.calculateDistanceKm(pickupLat, pickupLng, offer.getOriginLat(), offer.getOriginLng());
            calculated = true;
        }
        if (destLat != null && destLng != null && offer.getDestLat() != null && offer.getDestLng() != null) {
            detour += matchingEngine.calculateDistanceKm(destLat, destLng, offer.getDestLat(), offer.getDestLng());
            calculated = true;
        }
        return calculated ? Math.round(detour * 100.0) / 100.0 : null;
    }

    private BigDecimal tripNetOrGross(MobilityTrip t) {
        if (t.getDriverPayout() != null && t.getDriverPayout().compareTo(BigDecimal.ZERO) > 0) {
            return t.getDriverPayout();
        }
        return t.getFinalFare() != null ? t.getFinalFare() : (t.getQuotedTotal() != null ? t.getQuotedTotal() : BigDecimal.ZERO);
    }

    private MobilityServiceZoneDto toServiceZoneDto(MobilityServiceZone zone) {
        return MobilityServiceZoneDto.builder()
                .id(zone.getId())
                .name(zone.getName())
                .centerLat(zone.getCenterLat())
                .centerLng(zone.getCenterLng())
                .radiusKm(zone.getRadiusKm())
                .active(zone.isActive())
                .build();
    }

    private MobilityTrip findTripForUser(AppUser user, Long tripId) {
        MobilityTrip trip = tripRepo.findById(tripId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Trip not found"));
        if (!trip.getPassenger().getId().equals(user.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Not your trip");
        }
        return trip;
    }

    private MobilityDriver requireDriver(AppUser user) {
        return driverRepo.findByUserId(user.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Driver profile not found"));
    }

    private List<MobilityTripStatus> activeStatuses() {
        return List.of(
                MobilityTripStatus.REQUESTED, MobilityTripStatus.SEARCHING,
                MobilityTripStatus.ASSIGNED, MobilityTripStatus.DRIVER_ARRIVING,
                MobilityTripStatus.ARRIVED, MobilityTripStatus.PICKED_UP,
                MobilityTripStatus.IN_PROGRESS);
    }

    private BigDecimal rateForType(MobilityServiceType type) {
        return switch (type) {
            case BIKE       -> RATE_PER_KM_BIKE;
            case AUTO       -> RATE_PER_KM_AUTO;
            case CAB        -> RATE_PER_KM_CAB;
            case CARPOOL, GROUP_RIDE -> RATE_PER_KM_POOL;
        };
    }

    private String generateRef() {
        return "MB-" + (System.currentTimeMillis() % 100000000L);
    }

    private String generatePin() {
        return String.format("%04d", (int)(Math.random() * 9000) + 1000);
    }

    private String driverDisplayName(MobilityDriver driver) {
        AppUser u = driver.getUser();
        if (u.getFullName() != null) return u.getFullName();
        return "Driver #" + driver.getId();
    }

    // ── Mappers ───────────────────────────────────────────────────

    private MobilityTripDto toDto(MobilityTrip t) {
        MobilityTripDriverDto driverDto = null;
        if (t.getDriver() != null) {
            MobilityDriver d = t.getDriver();
            AppUser du = d.getUser();
            List<MobilityVehicle> vehicles = vehicleRepo.findByDriverIdAndActiveTrue(d.getId());
            MobilityVehicle v = vehicles.isEmpty() ? null : vehicles.get(0);
            var cachedLoc = locationCacheService != null
                    ? locationCacheService.getLocation(d.getId()).orElse(null)
                    : null;
            driverDto = MobilityTripDriverDto.builder()
                    .driverId(d.getId())
                    .driverName(driverDisplayName(d))
                    .phone(du.getPhone())
                    .vehicleModel(v != null ? v.getModel() : null)
                    .vehicleNumber(v != null ? v.getNumberPlate() : null)
                    .rating(d.getAvgRating())
                    .currentLat(cachedLoc != null ? cachedLoc.lat() : d.getCurrentLat())
                    .currentLng(cachedLoc != null ? cachedLoc.lng() : d.getCurrentLng())
                    .locationUpdatedAt(cachedLoc != null ? cachedLoc.updatedAt() : d.getLocationUpdatedAt())
                    .build();
        }
        return MobilityTripDto.builder()
                .id(t.getId())
                .tripRef(t.getTripRef())
                .serviceType(t.getServiceType().name())
                .status(t.getStatus().name())
                .pickup(MobilityTripDto.GeoPoint.builder()
                        .lat(t.getPickupLat()).lng(t.getPickupLng()).address(t.getPickupAddress()).build())
                .destination(MobilityTripDto.GeoPoint.builder()
                        .lat(t.getDestLat()).lng(t.getDestLng()).address(t.getDestAddress()).build())
                .pickupPin(t.getPickupPin())
                .driver(driverDto)
                .baseFare(t.getBaseFare())
                .distanceFare(t.getDistanceFare())
                .durationFare(t.getDurationFare())
                .taxes(t.getTaxes())
                .quotedTotal(t.getQuotedTotal())
                .finalFare(t.getFinalFare())
                .distanceKm(t.getDistanceKm() != null ? t.getDistanceKm().doubleValue() : 0)
                .etaMinutes(t.getEtaMinutes() != null ? t.getEtaMinutes() : 0)
                .paymentMethod(t.getPaymentMethod())
                .paymentStatus(t.getPaymentStatus())
                .paymentOrderId(t.getPaymentOrderId())
                .paymentRef(t.getPaymentRef())
                .gateway(t.getGateway())
                .refundStatus(t.getRefundStatus())
                .refundAmount(t.getRefundAmount())
                .receiptNumber(t.getReceiptNumber())
                .paidAt(t.getPaidAt())
                .serviceZoneId(t.getServiceZone() != null ? t.getServiceZone().getId() : null)
                .serviceZoneName(t.getServiceZone() != null ? t.getServiceZone().getName() : null)
                .passengerRating(t.getPassengerRating())
                .requestedAt(t.getRequestedAt())
                .completedAt(t.getCompletedAt())
                .build();
    }

    private MobilityDriverDto toDriverDto(MobilityDriver d) {
        List<MobilityVehicleDto> vehicles = vehicleRepo.findByDriverIdAndActiveTrue(d.getId())
                .stream().map(this::toVehicleDto).collect(Collectors.toList());
        return MobilityDriverDto.builder()
                .id(d.getId())
                .userId(d.getUser().getId())
                .driverName(driverDisplayName(d))
                .status(d.getStatus().name())
                .availability(d.getAvailability())
                .avgRating(d.getAvgRating())
                .totalTrips(d.getTotalTrips())
                .serviceZoneId(d.getServiceZone() != null ? d.getServiceZone().getId() : null)
                .serviceZoneName(d.getServiceZone() != null ? d.getServiceZone().getName() : null)
                .createdAt(d.getCreatedAt())
                .vehicles(vehicles)
                .build();
    }

    private MobilityVehicleDto toVehicleDto(MobilityVehicle v) {
        return MobilityVehicleDto.builder()
                .id(v.getId())
                .vehicleType(v.getVehicleType().name())
                .make(v.getMake())
                .model(v.getModel())
                .numberPlate(v.getNumberPlate())
                .color(v.getColor())
                .year(v.getYear())
                .active(v.isActive())
                .build();
    }

    private MobilityDriverDocumentDto toDocDto(MobilityDriverDocument d) {
        return MobilityDriverDocumentDto.builder()
                .id(d.getId())
                .docType(d.getDocType().name())
                .fileUrl(d.getFileUrl())
                .status(d.getStatus().name())
                .rejectReason(d.getRejectReason())
                .uploadedAt(d.getUploadedAt())
                .reviewedAt(d.getReviewedAt())
                .build();
    }

    private MobilityCarpoolOfferDto toCarpoolDto(MobilityCarpoolOffer o) {
        return toCarpoolDto(o, false);
    }

    private MobilityCarpoolOfferDto toCarpoolDto(MobilityCarpoolOffer o, boolean revealRoute) {
        AppUser u = o.getDriverUser();
        String name = u.getFullName() != null ? u.getFullName() : "Driver";
        return MobilityCarpoolOfferDto.builder()
                .id(o.getId())
                .driverUserId(u.getId())
                .driverName(name.trim())
                .rating(o.getDriverRating())
                .origin(revealRoute ? o.getOrigin() : "Pickup area (shared after joining)")
                .destination(revealRoute ? o.getDestination() : "Destination (shared after joining)")
                .journeyType(o.getJourneyType())
                .journeyDirection(o.getJourneyDirection())
                .hubCode(o.getHubCode())
                .contextName(o.getContextName())
                .airportDirection(o.getAirportDirection())
                .airportCode(o.getAirportCode())
                .airportName(o.getAirportName())
                .flightNumber(o.getFlightNumber())
                .terminal(o.getTerminal())
                .luggageCapacity(o.getLuggageCapacity() == null ? 0 : o.getLuggageCapacity())
                .departureTime(o.getDepartureTime())
                .totalSeats(o.getTotalSeats())
                .availableSeats(o.getAvailableSeats())
                .pricePerSeat(o.getPricePerSeat())
                .vehicleModel(o.getVehicleModel())
                .vehicleNumber(o.getVehicleNumber())
                .status(o.getStatus())
                .originLat(o.getOriginLat())
                .originLng(o.getOriginLng())
                .destLat(o.getDestLat())
                .destLng(o.getDestLng())
                .maxDetourKm(o.getMaxDetourKm())
                .allowCrossCommunity(o.isAllowCrossCommunity())
                .parentConsentRequired(o.isParentConsentRequired())
                .communityId(o.getCommunity() != null ? o.getCommunity().getId() : null)
                .communityName(o.getCommunity() != null ? o.getCommunity().getName() : null)
                .build();
    }

    private boolean canRevealRoute(AppUser user, MobilityCarpoolOffer offer) {
        return offer.getDriverUser().getId().equals(user.getId())
                || carpoolBookingRepo.findByOfferIdAndUserId(offer.getId(), user.getId())
                .map(booking -> "CONFIRMED".equals(booking.getStatus()))
                .orElse(false);
    }

    private AirportRideRequestDto toAirportRequestDto(MobilityAirportRideRequest r) {
        return AirportRideRequestDto.builder().id(r.getId()).direction(r.getDirection()).journeyType(r.getJourneyType())
                .airportCode(r.getAirportCode()).hubCode(r.getHubCode()).contextName(r.getContextName())
                .area(r.getArea()).travelAt(r.getTravelAt()).timeWindowMinutes(r.getTimeWindowMinutes())
                .seats(r.getSeats()).luggageCount(r.getLuggageCount()).flightNumber(r.getFlightNumber())
                .terminal(r.getTerminal()).status(r.getStatus())
                .pickupLat(r.getPickupLat()).pickupLng(r.getPickupLng())
                .destLat(r.getDestLat()).destLng(r.getDestLng())
                .maxDetourKm(r.getMaxDetourKm()).allowCrossCommunity(r.isAllowCrossCommunity())
                .autoReserve(r.isAutoReserve()).parentConsentRequired(r.isParentConsentRequired())
                .guardianName(r.getGuardianName()).guardianPhone(r.getGuardianPhone())
                .guardianConsentStatus(r.getGuardianConsentStatus()).guardianConsentedAt(r.getGuardianConsentedAt())
                .createdAt(r.getCreatedAt()).build();
    }

    private JourneySlotDto toJourneySlotDto(MobilityJourneySlot s) {
        return JourneySlotDto.builder().id(s.getId()).journeyType(s.getJourneyType()).direction(s.getDirection())
                .hubCode(s.getHubCode()).origin(s.getOrigin()).destination(s.getDestination())
                .departureTime(s.getDepartureTime().toString()).daysOfWeek(s.getDaysOfWeek())
                .seatCapacity(s.getSeatCapacity()).luggageCapacity(s.getLuggageCapacity())
                .pricePerSeat(s.getPricePerSeat()).status(s.getStatus())
                .originLat(s.getOriginLat()).originLng(s.getOriginLng())
                .destLat(s.getDestLat()).destLng(s.getDestLng())
                .maxDetourKm(s.getMaxDetourKm()).allowCrossCommunity(s.isAllowCrossCommunity())
                .autoGenerate(s.isAutoGenerate()).build();
    }

    private JourneyMatchProposalDto toJourneyMatchProposalDto(MobilityJourneyMatch match) {
        return JourneyMatchProposalDto.builder().id(match.getId()).requestId(match.getRequest().getId())
                .status(match.getStatus()).createdAt(match.getCreatedAt()).offer(toCarpoolDto(match.getOffer())).build();
    }

    private JourneyBookingDto toJourneyBookingDto(MobilityCarpoolBooking booking) {
        return toJourneyBookingDto(booking, false);
    }

    private JourneyBookingDto toJourneyBookingDto(MobilityCarpoolBooking booking, boolean offerOwner) {
        AppUser passenger = booking.getUser();
        return JourneyBookingDto.builder().id(booking.getId()).offerId(booking.getOffer().getId())
                .userId(passenger.getId()).userName(passenger.getFullName()).seats(booking.getSeats())
                .status(booking.getStatus())
                .totalAmount(booking.getTotalAmount()).paymentStatus(booking.getPaymentStatus())
                .paymentOrderId(booking.getPaymentOrderId())
                .guardianConsentStatus(booking.getGuardianConsentStatus())
                .guardianName(booking.getGuardianName()).guardianPhone(booking.getGuardianPhone())
                .bookedAt(booking.getBookedAt()).offer(toCarpoolDto(booking.getOffer(), true))
                .offerOwner(offerOwner).build();
    }
}
