package com.manacommunity.api.parking.unit;

import com.manacommunity.api.model.Community;
import com.manacommunity.api.parking.entity.*;
import com.manacommunity.api.parking.ev.entity.EvCharger;
import com.manacommunity.api.parking.ev.repository.EvChargerBookingRepository;
import com.manacommunity.api.parking.ev.repository.EvChargerRepository;
import com.manacommunity.api.parking.ev.repository.EvChargingRateRepository;
import com.manacommunity.api.parking.ev.repository.EvChargingSessionRepository;
import com.manacommunity.api.parking.ev.repository.EvTelemetryHeartbeatRepository;
import com.manacommunity.api.parking.ev.engine.EvBillingEngine;
import com.manacommunity.api.parking.ev.service.EvChargingService;
import com.manacommunity.api.parking.repository.*;
import com.manacommunity.api.parking.service.ParkingCommunityOperationsService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.cfbos.wallet.engine.WalletEngine;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ParkingPersistenceAndEvBookingTest {

    @Mock ParkingSlotRepository slotRepo;
    @Mock ParkingSpotRepository spotRepo;
    @Mock ParkingSlotReservationRepository reservationRepo;
    @Mock ParkingMarketplaceListingRepository listingRepo;
    @Mock ParkingMarketplaceBookingRepository bookingRepo;
    @Mock ParkingViolationRecordRepository violationRepo;
    @Mock ParkingWhitelistEntryRepository whitelistRepo;
    @Mock ParkingWaitlistEntryRepository waitlistRepo;
    @Mock ParkingSwapRequestRepository swapRepo;

    @Mock EvChargerRepository chargerRepo;
    @Mock EvChargerBookingRepository evBookingRepo;
    @Mock EvChargingRateRepository rateRepo;
    @Mock EvChargingSessionRepository sessionRepo;
    @Mock EvTelemetryHeartbeatRepository heartbeatRepo;
    @Mock ResidentVehicleRepository vehicleRepo;
    @Mock WalletEngine walletEngine;
    @Mock EvBillingEngine billingEngine;

    @Test
    void persistsParkingOperationsAndRejectsCrossCommunitySlotReservation() {
        ParkingCommunityOperationsService svc = new ParkingCommunityOperationsService(
                slotRepo, spotRepo, reservationRepo, listingRepo, bookingRepo,
                violationRepo, whitelistRepo, waitlistRepo, swapRepo);

        Community own = Community.builder().id(10L).build();
        Community other = Community.builder().id(20L).build();
        AppUser resident = AppUser.builder().id(5L).fullName("Asha").flatNo("A-101").community(own).build();

        when(slotRepo.findById(99L)).thenReturn(Optional.of(ParkingSlot.builder().id(99L).community(other).build()));
        assertThatThrownBy(() -> svc.reserveSlot(resident, Map.of("slotId", 99L, "vehicleNumber", "KA01AB1234")))
                .hasMessageContaining("another community");

        when(reservationRepo.save(any())).thenAnswer(i -> {
            ParkingSlotReservation r = i.getArgument(0);
            r.setId(1L);
            return r;
        });
        Map<String, Object> reserved = svc.reserveSlot(resident, Map.of("vehicleNumber", "ka01ab1234"));
        assertThat(reserved.get("status")).isEqualTo("CONFIRMED");
        assertThat(reserved.get("vehicleNumber")).isEqualTo("KA01AB1234");

        when(listingRepo.save(any())).thenAnswer(i -> {
            ParkingMarketplaceListing l = i.getArgument(0);
            l.setId(12L);
            l.setCreatedAt(Instant.now());
            return l;
        });
        Map<String, Object> listing = svc.createMarketplaceListing(resident, Map.of("spotNumber", "B1-12", "rateINR", 150));
        assertThat(listing.get("id")).isEqualTo("12");
        assertThat(listing.get("status")).isEqualTo("AVAILABLE");

        when(violationRepo.save(any())).thenAnswer(i -> {
            ParkingViolationRecord v = i.getArgument(0);
            v.setId(33L);
            v.setReportedAt(Instant.now());
            return v;
        });
        Map<String, Object> v = svc.reportViolation(resident, Map.of("offendingVehicleNumber", "KA05XY9999", "violationType", "WRONG_SLOT"));
        assertThat(v.get("id")).isEqualTo("33");
        assertThat(v.get("status")).isEqualTo("REPORTED");

        when(whitelistRepo.save(any())).thenAnswer(i -> {
            ParkingWhitelistEntry w = i.getArgument(0);
            w.setId(44L);
            w.setCreatedAt(Instant.now());
            return w;
        });
        Map<String, Object> wl = svc.addToWhitelist(resident, Map.of("vehicleNumber", "KA02ZZ1111"));
        assertThat(wl.get("status")).isEqualTo("ACTIVE");

        when(waitlistRepo.save(any())).thenAnswer(i -> {
            ParkingWaitlistEntry w = i.getArgument(0);
            w.setId(55L);
            w.setCreatedAt(Instant.now());
            return w;
        });
        when(waitlistRepo.countByCommunityIdAndStatus(10L, "WAITING")).thenReturn(1L);
        Map<String, Object> wait = svc.joinWaitlist(resident, Map.of("preferredLevel", "B1"));
        assertThat(wait.get("queuePosition")).isEqualTo(1);

        when(swapRepo.save(any())).thenAnswer(i -> {
            ParkingSwapRequest s = i.getArgument(0);
            s.setId(66L);
            s.setCreatedAt(Instant.now());
            return s;
        });
        Map<String, Object> swap = svc.requestSwap(resident, Map.of("targetSpotNumber", "B1-19", "targetOwnerFlat", "A-102"));
        assertThat(swap.get("status")).isEqualTo("PENDING_NEIGHBOR");
    }

    @Test
    void booksEvChargerSlotAndRejectsOverlappingWindow() {
        EvChargingService evSvc = new EvChargingService(
                chargerRepo, evBookingRepo, rateRepo, sessionRepo, heartbeatRepo, vehicleRepo, walletEngine, billingEngine);

        Community own = Community.builder().id(10L).build();
        AppUser resident = AppUser.builder().id(5L).fullName("Asha").community(own).build();
        EvCharger charger = EvCharger.builder().id(3L).community(own).deviceId("EV-3").build();

        when(chargerRepo.findByIdAndCommunityId(3L, 10L)).thenReturn(Optional.of(charger));
        when(evBookingRepo.findByCommunityIdAndChargerIdAndBookingDateAndStatus(10L, 3L, LocalDate.of(2026, 12, 26), "CONFIRMED"))
                .thenReturn(List.of());
        when(evBookingRepo.save(any())).thenAnswer(i -> {
            var b = i.getArgument(0, com.manacommunity.api.parking.ev.entity.EvChargerBooking.class);
            b.setId(91L);
            return b;
        });

        Map<String, Object> booked = evSvc.bookChargerSlot(
                resident, 3L, "KA01EV0001", LocalDate.of(2026, 12, 26), LocalTime.of(10, 0), 2);
        assertThat(booked.get("bookingId")).isEqualTo(91L);
        assertThat(booked.get("status")).isEqualTo("CONFIRMED");

        when(evBookingRepo.findByCommunityIdAndChargerIdAndBookingDateAndStatus(10L, 3L, LocalDate.of(2026, 12, 26), "CONFIRMED"))
                .thenReturn(List.of(com.manacommunity.api.parking.ev.entity.EvChargerBooking.builder()
                        .startTime(LocalTime.of(10, 0)).durationHours(2).build()));
        assertThatThrownBy(() -> evSvc.bookChargerSlot(
                resident, 3L, "KA01EV0002", LocalDate.of(2026, 12, 26), LocalTime.of(11, 0), 1))
                .hasMessageContaining("already reserved");
    }
}
