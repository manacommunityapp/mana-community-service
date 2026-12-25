package com.manacommunity.api.slice.controller;

import com.manacommunity.api.model.Community;
import com.manacommunity.api.parking.controller.ParkingController;
import com.manacommunity.api.parking.entity.ParkingSlot;
import com.manacommunity.api.parking.entity.ResidentVehicle;
import com.manacommunity.api.parking.repository.ParkingSlotRepository;
import com.manacommunity.api.parking.repository.ParkingVisitorPassRepository;
import com.manacommunity.api.parking.repository.ResidentVehicleRepository;
import com.manacommunity.api.parking.service.ParkingCommunityOperationsService;
import com.manacommunity.api.parking.service.ParkingService;
import com.manacommunity.api.parking.service.ParkingSlotService;
import com.manacommunity.api.service.PermissionCheckService;
import com.manacommunity.api.support.BaseWebMvcTest;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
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

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

import static com.manacommunity.api.parking.entity.ParkingSlot.SlotStatus.AVAILABLE;
import static com.manacommunity.api.parking.entity.ParkingSlot.SlotStatus.MAINTENANCE;
import static com.manacommunity.api.parking.entity.ParkingSlot.SlotStatus.OCCUPIED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;
import static org.springframework.http.HttpMethod.DELETE;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.http.HttpMethod.PUT;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ParkingController.class)
@AutoConfigureMockMvc(addFilters = false)
@Import({ParkingSlotService.class, PermissionCheckService.class})
@DisplayName("Parking vehicles and slots - who may do what")
class ParkingAccessControllerTest extends BaseWebMvcTest {

    private static final String VEHICLES = "/api/parking/vehicles", SLOTS = "/api/parking/slots";
    private static final long OWN = 1, OTHER = 2, CAR = 50;
    private static final long HELD = 10, FREE = 11, NEIGHBOURS = 12, BROKEN = 13, FOREIGN = 20;

    @MockitoBean ParkingSlotRepository slotRepo;
    @MockitoBean ResidentVehicleRepository vehicleRepo;
    @MockitoBean ParkingService parkingService;
    @MockitoBean ParkingVisitorPassRepository visitorPasses;
    @MockitoBean ParkingCommunityOperationsService operationsService;
    @MockitoBean LoggedInUserService loggedInUserService;

    private final Map<Long, ParkingSlot> slots = new TreeMap<>();
    private final Map<Long, ResidentVehicle> vehicles = new TreeMap<>();
    private final Community own = Community.builder().id(OWN).parkingLimitPerFlat(2).build();
    private final Community other = Community.builder().id(OTHER).build();

    private final AppUser owner = user(11, "MEMBER", own, "A-1");
    private final AppUser neighbour = user(12, "MEMBER", own, "A-2");
    private final AppUser manager = user(13, "FACILITY_MANAGER", own, null);
    private final AppUser outsideManager = user(14, "FACILITY_MANAGER", other, null);
    private final AppUser outsideAdmin = user(15, "ADMIN", other, null);
    private final AppUser platformAdmin = user(16, "SUPER_ADMIN", null, null);

    @BeforeEach
    void fakeDatabase() {
        when(loggedInUserService.resolve(any())).thenAnswer(i -> ((UserPrincipal) i.getArgument(0)).getUser());
        when(communityModuleRepository.isModuleEnabled(anyLong(), anyString())).thenReturn(true);
        when(rolePermissionRepository.findPermissionKeysForRole("FACILITY_MANAGER", OWN)).thenReturn(List.of("Manage Parking"));
        when(rolePermissionRepository.findPermissionKeysForRole("FACILITY_MANAGER", OTHER)).thenReturn(List.of("Manage Parking"));

        slot(HELD, own, owner, OCCUPIED).setVehicleId(CAR);
        slot(FREE, own, null, AVAILABLE);
        slot(NEIGHBOURS, own, neighbour, OCCUPIED);
        slot(BROKEN, own, null, MAINTENANCE);
        slot(FOREIGN, other, null, AVAILABLE);
        vehicles.put(CAR, ResidentVehicle.builder().id(CAR).community(own).owner(owner).numberPlate("TS09AB1234")
                .parkingSlot(slots.get(HELD)).build());

        when(slotRepo.findById(anyLong())).thenAnswer(i -> Optional.ofNullable(slots.get(i.<Long>getArgument(0))));
        when(slotRepo.save(any())).thenAnswer(i -> i.getArgument(0));
        when(slotRepo.findByCommunityIdAndStatusOrderBySlotNumberAsc(anyLong(), any())).thenAnswer(i -> slots.values()
                .stream().filter(s -> s.getCommunity().getId().equals(i.getArgument(0))
                        && s.getStatus() == i.getArgument(1)).toList());
        doAnswer(i -> slots.remove(i.<Long>getArgument(0))).when(slotRepo).deleteById(anyLong());
        when(vehicleRepo.findById(anyLong())).thenAnswer(i -> Optional.ofNullable(vehicles.get(i.<Long>getArgument(0))));
        when(vehicleRepo.save(any())).thenAnswer(i -> {
            ResidentVehicle vehicle = i.getArgument(0);
            if (vehicle.getId() == null) vehicle.setId(60L);
            vehicles.put(vehicle.getId(), vehicle);
            return vehicle;
        });
        doAnswer(i -> vehicles.remove(i.<ResidentVehicle>getArgument(0).getId())).when(vehicleRepo).delete(any());
    }

    @AfterEach
    void signOut() {
        TestSecurityContextHolder.clearContext();
    }

    @Test
    void onlyTheOwnerOrAParkingManagerOfTheSocietyChangesAVehicle() throws Exception {
        String path = VEHICLES + "/" + CAR;
        call(PUT, path, neighbour, vehicle("STOLEN1", HELD), 403);
        call(PUT, path, outsideManager, vehicle("STOLEN2", HELD), 404);
        call(PUT, path, outsideAdmin, vehicle("STOLEN3", HELD), 404);
        assertThat(vehicles.get(CAR).getNumberPlate()).isEqualTo("TS09AB1234");

        call(PUT, path, owner, vehicle("TS09AB0001", HELD), 200).andExpect(jsonPath("$.parkingSlotId").value(HELD));
        call(PUT, path, manager, vehicle("TS09AB0002", HELD), 200).andExpect(jsonPath("$.ownerId").value(11));
        call(PUT, path, platformAdmin, vehicle("TS09AB0003", HELD), 200);
        call(PUT, VEHICLES + "/999", manager, vehicle("X", HELD), 404);
    }

    @Test
    void onlyTheOwnerOrAParkingManagerOfTheSocietyRemovesAVehicle() throws Exception {
        String path = VEHICLES + "/" + CAR;
        call(DELETE, path, neighbour, null, 403);
        call(DELETE, path, outsideManager, null, 404);
        call(DELETE, path, outsideAdmin, null, 404);
        assertThat(vehicles).containsKey(CAR);
        assertThat(slots.get(HELD).getStatus()).isEqualTo(OCCUPIED);

        call(DELETE, path, owner, null, 204);
        assertThat(vehicles).isEmpty();
        assertThat(slots.get(HELD).getStatus()).isEqualTo(AVAILABLE);
    }

    @Test
    void aManagerRemovesAVehicleOfTheirSociety() throws Exception {
        call(DELETE, VEHICLES + "/" + CAR, manager, null, 204);
        assertThat(vehicles).isEmpty();
    }

    @Test
    void aVehicleTakesOnlyItsOwnersSlotOrAFreeOne() throws Exception {
        String path = VEHICLES + "/" + CAR;
        call(PUT, path, owner, vehicle("P", NEIGHBOURS), 400);
        call(PUT, path, owner, vehicle("P", BROKEN), 400);
        call(PUT, path, owner, vehicle("P", FOREIGN), 404);
        call(PUT, path, manager, vehicle("P", NEIGHBOURS), 400);
        assertThat(slots.get(NEIGHBOURS).getAssignedTo()).isSameAs(neighbour);

        call(PUT, path, manager, vehicle("P", FREE), 200).andExpect(jsonPath("$.parkingSlotId").value(FREE));
        assertThat(slots.get(FREE).getAssignedTo()).as("taken for the owner, not the manager").isSameAs(owner);
        assertThat(slots.get(FREE).getVehicleId()).isEqualTo(CAR);
        assertThat(slots.get(HELD).getAssignedTo()).as("the old slot stays with its holder").isSameAs(owner);
        assertThat(slots.get(HELD).getVehicleId()).isNull();
    }

    @Test
    void takingAFreeSlotCountsTowardsTheFlatsLimit() throws Exception {
        own.setParkingLimitPerFlat(1);
        call(PUT, VEHICLES + "/" + CAR, owner, vehicle("P", FREE), 400);
        call(POST, VEHICLES, owner, vehicle("NEW1", FREE), 400);
        call(POST, VEHICLES, owner, vehicle("NEW1", NEIGHBOURS), 400);
        call(POST, VEHICLES, owner, vehicle("NEW1", FOREIGN), 404);
        assertThat(slots.get(FREE).getStatus()).isEqualTo(AVAILABLE);
        call(POST, VEHICLES, owner, vehicle("NEW1", HELD), 201);
    }

    @Test
    void removingAVehicleLeftOnSomeoneElsesSlotDoesNotFreeIt() throws Exception {
        vehicles.get(CAR).setParkingSlot(slots.get(NEIGHBOURS));
        call(DELETE, VEHICLES + "/" + CAR, owner, null, 204);
        assertThat(slots.get(NEIGHBOURS).getAssignedTo()).isSameAs(neighbour);
        assertThat(slots.get(NEIGHBOURS).getStatus()).isEqualTo(OCCUPIED);
    }

    @Test
    void onlyManagersOfTheSocietyChangeItsSlots() throws Exception {
        String path = SLOTS + "/" + HELD, slot = "{\"slotNumber\":\"RENAMED\"}";
        for (AppUser resident : List.of(owner, neighbour)) {
            call(PUT, path, resident, slot, 403);
            call(POST, path + "/release", resident, null, 403);
            call(DELETE, path, resident, null, 403);
        }
        for (AppUser outsider : List.of(outsideManager, outsideAdmin)) {
            call(PUT, path, outsider, slot, 404);
            call(POST, path + "/release", outsider, null, 404);
            call(DELETE, path, outsider, null, 404);
        }
        assertThat(slots.get(HELD).getSlotNumber()).isEqualTo("P-10");
        assertThat(slots.get(HELD).getAssignedTo()).isSameAs(owner);

        call(PUT, path, manager, slot, 200).andExpect(jsonPath("$.slotNumber").value("RENAMED"));
        call(POST, path + "/release", manager, null, 200).andExpect(jsonPath("$.status").value("AVAILABLE"));
        call(DELETE, path, manager, null, 204);
        assertThat(slots).doesNotContainKey(HELD);
        call(POST, SLOTS + "/" + NEIGHBOURS + "/release", platformAdmin, null, 200);
    }

    private ResultActions call(HttpMethod method, String path, AppUser caller, String body, int expected) throws Exception {
        var authorities = List.of(new SimpleGrantedAuthority("ROLE_" + caller.getRole()));
        var principal = new UserPrincipal(caller.getId(), "u@example.test", null, authorities, caller);
        TestSecurityContextHolder.setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, authorities));
        MockHttpServletRequestBuilder call = request(method, path);
        if (body != null) call.contentType("application/json").content(body);
        return mockMvc.perform(call).andExpect(status().is(expected));
    }

    private ParkingSlot slot(long id, Community community, AppUser holder, ParkingSlot.SlotStatus status) {
        ParkingSlot slot = ParkingSlot.builder().id(id).community(community).slotNumber("P-" + id)
                .slotType(ParkingSlot.SlotType.COVERED).status(status).assignedTo(holder).build();
        slots.put(id, slot);
        return slot;
    }

    private static String vehicle(String plate, long slotId) {
        return "{\"numberPlate\":\"%s\",\"vehicleType\":\"CAR\",\"primary\":true,\"parkingSlotId\":%d}".formatted(plate, slotId);
    }

    private static AppUser user(long id, String role, Community community, String flat) {
        return AppUser.builder().id(id).role(role).fullName("User " + id).flatNo(flat).community(community).build();
    }
}
