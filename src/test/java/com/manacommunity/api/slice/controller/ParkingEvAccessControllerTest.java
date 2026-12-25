package com.manacommunity.api.slice.controller;

import com.manacommunity.api.security.AuditService;
import com.manacommunity.api.notification.resident.ResidentNoticeRequested;
import com.manacommunity.api.notification.resident.ResidentNotifier;
import com.manacommunity.api.parking.entity.ParkingBooking;
import com.manacommunity.api.parking.entity.VehicleSticker;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.parking.controller.ParkingEvController;
import com.manacommunity.api.parking.entity.EvCharger;
import com.manacommunity.api.parking.entity.EvChargingSession;
import com.manacommunity.api.parking.entity.ParkingBay;
import com.manacommunity.api.parking.entity.ParkingSlot;
import com.manacommunity.api.parking.repository.EvChargerRepository;
import com.manacommunity.api.parking.repository.EvChargingSessionRepository;
import com.manacommunity.api.parking.repository.ParkingBayRepository;
import com.manacommunity.api.parking.repository.ParkingBookingRepository;
import com.manacommunity.api.parking.repository.ParkingSessionRepository;
import com.manacommunity.api.parking.repository.ParkingSlotBookingRepository;
import com.manacommunity.api.parking.repository.ParkingSlotRepository;
import com.manacommunity.api.parking.repository.ParkingViolationRecordRepository;
import com.manacommunity.api.parking.repository.VehicleStickerRepository;
import com.manacommunity.api.parking.service.EvChargerQueueService;
import com.manacommunity.api.parking.service.ParkingSessionService;
import com.manacommunity.api.parking.service.VisitorParkingService;
import com.manacommunity.api.parking.service.WrongParkingService;
import com.manacommunity.api.support.BaseWebMvcTest;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.context.TestSecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ParkingEvController.class)
@AutoConfigureMockMvc(addFilters = false)
@Import({VisitorParkingService.class, EvChargerQueueService.class, WrongParkingService.class})
@DisplayName("Visitor bays, chargers and violations - whose society")
class ParkingEvAccessControllerTest extends BaseWebMvcTest {

    private static final String EV = "/api/parking-ev";
    private static final long OWN = 7, OTHER = 8;

    @MockitoBean ParkingBayRepository bays;
    @MockitoBean ParkingBookingRepository bookings;
    @MockitoBean EvChargerRepository chargers;
    @MockitoBean EvChargingSessionRepository sessions;
    @MockitoBean VehicleStickerRepository stickers;
    @MockitoBean ParkingViolationRecordRepository violationRecords;
    @MockitoBean ResidentNotifier notifier;

    private final AppUser resident = user(11, "MEMBER", OWN, "A-1");
    private final AppUser guard = user(12, "GUARD", OWN, null);
    private final AppUser manager = user(13, "FACILITY_MANAGER", OWN, null);
    private final AppUser platformAdmin = user(14, "SUPER_ADMIN", null, null);

    @BeforeEach
    void saves() {
        when(bays.save(any())).thenAnswer(i -> i.getArgument(0));
        when(chargers.save(any())).thenAnswer(i -> i.getArgument(0));
        when(sessions.save(any())).thenAnswer(i -> i.getArgument(0));
        when(violationRecords.save(any())).thenAnswer(i -> i.getArgument(0));
    }

    @AfterEach
    void signOut() {
        TestSecurityContextHolder.clearContext();
    }

    @Test
    void everyRequestIsAboutTheCallersSociety() throws Exception {
        for (String path : List.of("/status?", "/bays?", "/ev/chargers?", "/violations?", "/violation/check?vehicleNumber=X&",
                "/ev/unbilled?flatNumber=A-1&")) {
            call(GET, EV + path, resident, null, 200);
            call(GET, EV + path + "communityId=" + OWN, resident, null, 200);
            call(GET, EV + path + "communityId=" + OTHER, resident, null, 404);
            call(GET, EV + path, platformAdmin, null, 400);
        }
        call(GET, EV + "/bays?communityId=" + OTHER, platformAdmin, null, 200);
        verify(bays, never()).findByCommunityId(1L);
        verify(chargers, never()).findByCommunityId(OTHER);
    }

    @Test
    void theGateWorksOnItsOwnSocietyOnly() throws Exception {
        String foreign = "{\"communityId\":\"8\",\"vehicleNumber\":\"X\",\"vehicleType\":\"SEDAN\",\"violationType\":\"FIRE_LANE\"}";
        String unnamed = "{\"vehicleNumber\":\"X\",\"vehicleType\":\"SEDAN\",\"violationType\":\"FIRE_LANE\"}";
        for (String path : List.of("/visitor/allocate", "/visitor/release", "/violation/report")) {
            call(POST, EV + path, guard, foreign, 404);
        }
        when(bays.findByCurrentVehicle(OWN, "X")).thenReturn(Optional.of(new ParkingBay()));
        for (String path : List.of("/visitor/allocate", "/visitor/release", "/violation/report")) {
            call(POST, EV + path, guard, unnamed, 200);
        }
        verify(bays).findAvailableVisitorBays(eq(OWN), anyString());
        verify(stickers).findByVehicle(OWN, "X");
    }

    @Test
    void aReportOnAVisitorsVehicleIsRecordedAndSaysNobodyWasTold() throws Exception {
        ParkingBooking booking = new ParkingBooking();
        booking.setVehicleNumber("X");
        when(bookings.findActiveByVehicle(OWN, "X")).thenReturn(Optional.of(booking));
        report().andExpect(jsonPath("$.recorded").value(true)).andExpect(jsonPath("$.ownerNotified").value(false))
                .andExpect(jsonPath("$.message").value("The report is recorded on the visitor's booking. Nobody has been notified."));
        verify(bookings).save(booking);
        assertThat(booking.getWrongParkDetected()).isTrue();
        verify(notifier, never()).notify(any());
    }

    @Test
    void aReportOnAResidentsVehicleNotifiesTheOwnerAndRecordsWithoutNamingThem() throws Exception {
        when(stickers.findByVehicle(OWN, "X")).thenReturn(Optional.of(sticker()));
        when(notifier.notify(any())).thenReturn(true);
        report().andExpect(jsonPath("$.recorded").value(true)).andExpect(jsonPath("$.ownerNotified").value(true))
                .andExpect(jsonPath("$.message").value("The owner has been notified in the app and the report has been recorded."))
                .andExpect(jsonPath("$.ownerFlat").doesNotExist()).andExpect(jsonPath("$.assignedBay").doesNotExist());
        verify(violationRecords).save(any());
        ArgumentCaptor<ResidentNoticeRequested> notice = ArgumentCaptor.forClass(ResidentNoticeRequested.class);
        verify(notifier).notify(notice.capture());
        assertThat(notice.getValue().userId()).isEqualTo(77L);
        assertThat(notice.getValue().communityId()).isEqualTo(OWN);
        assertThat(notice.getValue().body()).contains("X", "fire lane");
    }

    @Test
    void aNoticeThatCouldNotBeSentStillRecordsOnRegisteredVehicle() throws Exception {
        when(stickers.findByVehicle(OWN, "X")).thenReturn(Optional.of(sticker()));
        report().andExpect(jsonPath("$.recorded").value(true)).andExpect(jsonPath("$.ownerNotified").value(false))
                .andExpect(jsonPath("$.message").value("The report has been recorded, though the owner could not be notified."));
        verify(violationRecords).save(any());
    }

    @Test
    void aReportOnAnUnknownVehicleClaimsNothing() throws Exception {
        report().andExpect(jsonPath("$.recorded").value(false)).andExpect(jsonPath("$.ownerNotified").value(false))
                .andExpect(jsonPath("$.message").value("This vehicle is not registered here and has no visitor booking, so the report is not recorded and nobody has been notified."));
        verify(bookings, never()).save(any());
        verify(notifier, never()).notify(any());
        call(POST, EV + "/violation/report", guard, "{\"vehicleNumber\":\" \",\"violationType\":\"FIRE_LANE\"}", 400);
        call(POST, EV + "/violation/report", guard, "{\"vehicleNumber\":\"X\"}", 400);
    }

    @Test
    void onlyTheGateAndTheOfficeSeeWhichFlatAVehicleBelongsTo() throws Exception {
        when(stickers.findByVehicle(OWN, "X")).thenReturn(Optional.of(sticker()));
        String check = EV + "/violation/check?vehicleNumber=X";
        call(GET, check, resident, null, 200).andExpect(jsonPath("$.registered").value(true))
                .andExpect(jsonPath("$.flatNumber").isEmpty()).andExpect(jsonPath("$.assignedBay").isEmpty());
        call(GET, check, guard, null, 200).andExpect(jsonPath("$.flatNumber").value("C-9"));
        call(GET, check, manager, null, 200).andExpect(jsonPath("$.flatNumber").value("C-9"));
    }

    private ResultActions report() throws Exception {
        return call(POST, EV + "/violation/report", guard, "{\"vehicleNumber\":\"X\",\"violationType\":\"FIRE_LANE\"}", 200)
                .andExpect(jsonPath("$.notificationToken").doesNotExist())
                .andExpect(jsonPath("$.notificationActions").doesNotExist());
    }

    private static VehicleSticker sticker() {
        VehicleSticker sticker = new VehicleSticker();
        sticker.setVehicleNumber("X");
        sticker.setFlatNumber("C-9");
        sticker.setOwnerUserId(77L);
        return sticker;
    }

    @Test
    void newBaysAndChargersNeverOverwriteAnExistingOne() throws Exception {
        call(POST, EV + "/bays", manager, "{\"id\":99,\"communityId\":8,\"basement\":\"B1\"}", 404);
        call(POST, EV + "/ev/chargers", manager, "{\"id\":99,\"communityId\":8}", 404);
        verify(bays, never()).save(any());
        verify(chargers, never()).save(any());
        call(POST, EV + "/bays", manager, "{\"id\":99,\"basement\":\"B1\"}", 200)
                .andExpect(jsonPath("$.id").isEmpty()).andExpect(jsonPath("$.communityId").value(OWN));
        call(POST, EV + "/ev/chargers", manager, "{\"id\":99}", 200)
                .andExpect(jsonPath("$.id").isEmpty()).andExpect(jsonPath("$.communityId").value(OWN));
    }

    @Test
    void chargingIsBilledToTheResidentsOwnFlat() throws Exception {
        EvCharger foreign = charger(90, OTHER), own = charger(91, OWN);
        when(chargers.findByIdWithLock(90L)).thenReturn(Optional.of(foreign));
        when(chargers.findByIdWithLock(91L)).thenReturn(Optional.of(own));
        when(chargers.findAvailableChargers(OWN)).thenReturn(List.of(own));

        call(POST, EV + "/ev/reserve", resident,
                "{\"flatNumber\":\"B-9\",\"userId\":\"99\",\"vehicleNumber\":\"X\",\"preferredChargerId\":\"90\"}", 200)
                .andExpect(jsonPath("$.chargerCode").value("C91"));
        ArgumentCaptor<EvChargingSession> saved = ArgumentCaptor.forClass(EvChargingSession.class);
        verify(sessions).save(saved.capture());
        assertThat(saved.getValue().getFlatNumber()).isEqualTo("A-1");
        assertThat(saved.getValue().getUserId()).isEqualTo(11L);
        assertThat(saved.getValue().getCommunityId()).isEqualTo(OWN);
        assertThat(foreign.getStatus()).isEqualTo("AVAILABLE");

        call(POST, EV + "/ev/reserve", manager, "{\"flatNumber\":\"B-9\",\"vehicleNumber\":\"X\"}", 200);
        call(POST, EV + "/ev/reserve", manager, "{\"vehicleNumber\":\"X\"}", 400);
        call(GET, EV + "/ev/unbilled?flatNumber=B-9", resident, null, 403);
        call(GET, EV + "/ev/unbilled?flatNumber=B-9", manager, null, 200);
    }

    @Test
    void onlyWhoeverStartedASessionOrTheOfficeEndsIt() throws Exception {
        EvChargingSession session = new EvChargingSession();
        session.setId(5L);
        session.setUserId(11L);
        session.setCommunityId(OWN);
        session.setChargerId(91L);
        session.setStartTime(Instant.now());
        when(sessions.findById(5L)).thenReturn(Optional.of(session));
        when(chargers.findById(91L)).thenReturn(Optional.of(charger(91, OWN)));

        String end = EV + "/ev/end-session/5";
        for (AppUser stranger : List.of(user(21, "MEMBER", OWN, "A-2"), user(22, "FACILITY_MANAGER", OTHER, null))) {
            int refused = call(POST, end, stranger, null, null).andReturn().getResponse().getStatus();
            assertThat(refused).isIn(403, 404);
        }
        assertThat(session.getEndTime()).isNull();
        call(POST, end, resident, null, 200);
    }

    @Test
    void aVisitorIsNotBookedOntoANeighboursSlot() {
        ParkingSlotRepository slots = mock(ParkingSlotRepository.class);
        ParkingSlotBookingRepository slotBookings = mock(ParkingSlotBookingRepository.class);
        when(slotBookings.save(any())).thenAnswer(i -> i.getArgument(0));
        ParkingSessionService service = new ParkingSessionService(mock(ParkingSessionRepository.class), slotBookings, slots,
                mock(EntityManager.class), mock(AuditService.class));
        when(slots.findById(3L)).thenReturn(Optional.of(ParkingSlot.builder().id(3L).slotNumber("P-3")
                .community(Community.builder().id(OWN).build()).assignedTo(resident).build()));

        assertThatThrownBy(() -> service.bookVisitorParking(OWN, 21L, 3L, "G", "X", LocalDate.now(), LocalTime.NOON, LocalTime.MAX))
                .hasMessageContaining("assigned to another resident");
        verify(slotBookings, never()).save(any());
        assertThat(service.bookVisitorParking(OWN, 11L, 3L, "G", "X", LocalDate.now(), LocalTime.NOON, LocalTime.MAX)).isNotNull();
    }

    private ResultActions call(HttpMethod method, String path, AppUser caller, String body, Integer expected) throws Exception {
        var authorities = List.of(new SimpleGrantedAuthority("ROLE_" + caller.getRole()));
        var principal = new UserPrincipal(caller.getId(), "u@example.test", null, authorities, caller);
        TestSecurityContextHolder.setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, authorities));
        MockHttpServletRequestBuilder call = request(method, path);
        if (body != null) call.contentType("application/json").content(body);
        ResultActions result = mockMvc.perform(call);
        return expected == null ? result : result.andExpect(status().is(expected));
    }

    private static EvCharger charger(long id, long community) {
        EvCharger charger = new EvCharger();
        charger.setId(id);
        charger.setCommunityId(community);
        charger.setChargerCode("C" + id);
        charger.setStatus("AVAILABLE");
        charger.setPowerKw(BigDecimal.TEN);
        charger.setRatePerKwh(BigDecimal.TEN);
        return charger;
    }

    private static AppUser user(long id, String role, Long community, String flat) {
        return AppUser.builder().id(id).role(role).flatNo(flat)
                .community(community == null ? null : Community.builder().id(community).build()).build();
    }
}
