package com.manacommunity.api.parking.service;

import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.parking.dto.*;
import com.manacommunity.api.parking.entity.ParkingSlot;
import com.manacommunity.api.parking.entity.ResidentVehicle;
import com.manacommunity.api.parking.repository.ParkingSlotRepository;
import com.manacommunity.api.parking.repository.ResidentVehicleRepository;
import com.manacommunity.api.security.AccessRules;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class ParkingSlotService {

    private final ParkingSlotRepository slotRepository;
    private final ResidentVehicleRepository vehicleRepository;
    private final AppUserRepository userRepository;

    // ── Parking Slots ────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<ParkingSlotResponse> getSlots(Long communityId) {
        return slotRepository.findByCommunityIdOrderBySlotNumberAsc(communityId)
                .stream().map(this::toSlotResponse).toList();
    }

    @Transactional(readOnly = true)
    public List<ParkingSlotResponse> getAvailableSlots(Long communityId) {
        return slotRepository.findByCommunityIdAndStatusOrderBySlotNumberAsc(communityId, ParkingSlot.SlotStatus.AVAILABLE)
                .stream().map(this::toSlotResponse).toList();
    }

    @Transactional
    public ParkingSlotResponse createSlot(AppUser caller, ParkingSlotRequest req) {
        Long communityId = requireCommunity(caller);

        if (slotRepository.findByCommunityIdAndSlotNumber(communityId, req.slotNumber()).isPresent()) {
            throw new InvalidInputException("Slot number " + req.slotNumber() + " already exists in this community.");
        }

        ParkingSlot slot = ParkingSlot.builder()
                .community(caller.getCommunity())
                .slotNumber(req.slotNumber())
                .zone(req.zone())
                .floor(req.floor())
                .slotType(parseSlotType(req.slotType()))
                .notes(req.notes())
                .build();

        return toSlotResponse(slotRepository.save(slot));
    }

    @Transactional
    public ParkingSlotResponse updateSlot(AppUser caller, Long slotId, ParkingSlotRequest req) {
        ParkingSlot slot = requireSlot(caller, slotId);

        slot.setSlotNumber(req.slotNumber());
        slot.setZone(req.zone());
        slot.setFloor(req.floor());
        slot.setSlotType(parseSlotType(req.slotType()));
        slot.setNotes(req.notes());

        return toSlotResponse(slotRepository.save(slot));
    }

    @Transactional
    public ParkingSlotResponse assignSlot(Long slotId, Long userId, AppUser caller) {
        Long communityId = requireCommunity(caller);
        ParkingSlot slot = requireSlot(slotId, communityId);
        AppUser resident = userRepository.findById(userId)
                .filter(u -> u.getCommunity() != null && communityId.equals(u.getCommunity().getId()))
                .orElseThrow(() -> new ResourceNotFoundException("Resident", userId));

        if (slot.getStatus() == ParkingSlot.SlotStatus.OCCUPIED) {
            throw new InvalidInputException("Slot " + slot.getSlotNumber() + " is already occupied.");
        }

        assertWithinFlatLimit(caller.getCommunity() != null ? caller.getCommunity().getParkingLimitPerFlat() : null,
                slotRepository.findByCommunityIdAndStatusOrderBySlotNumberAsc(communityId, ParkingSlot.SlotStatus.OCCUPIED),
                resident);

        slot.setAssignedTo(resident);
        slot.setStatus(ParkingSlot.SlotStatus.OCCUPIED);
        return toSlotResponse(slotRepository.save(slot));
    }

    /** A flat may hold only as many slots as the society allows, counting every resident of that flat. */
    public static void assertWithinFlatLimit(Integer limit, List<ParkingSlot> occupied, AppUser resident) {
        if (limit == null || resident.getFlatNo() == null || resident.getFlatNo().isBlank()) {
            return;
        }
        String flat = resident.getFlatNo().trim();
        long held = occupied.stream()
                .filter(s -> s.getAssignedTo() != null && s.getAssignedTo().getFlatNo() != null
                        && s.getAssignedTo().getFlatNo().trim().equalsIgnoreCase(flat))
                .count();
        if (held >= limit) {
            throw new InvalidInputException("Flat " + flat + " already holds " + held + " parking slot" + (held == 1 ? "" : "s")
                    + "; the society allows " + limit + " per flat.");
        }
    }

    @Transactional
    public ParkingSlotResponse releaseSlot(AppUser caller, Long slotId) {
        ParkingSlot slot = requireSlot(caller, slotId);

        slot.setAssignedTo(null);
        slot.setVehicleId(null);
        slot.setStatus(ParkingSlot.SlotStatus.AVAILABLE);
        return toSlotResponse(slotRepository.save(slot));
    }

    @Transactional
    public void deleteSlot(AppUser caller, Long slotId) {
        requireSlot(caller, slotId);
        List<ResidentVehicle> linked = vehicleRepository.findByParkingSlotId(slotId);
        for (ResidentVehicle v : linked) {
            v.setParkingSlot(null);
            vehicleRepository.save(v);
        }
        slotRepository.deleteById(slotId);
    }

    // ── Resident Vehicles ────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<ResidentVehicleResponse> getVehicles(Long communityId) {
        return vehicleRepository.findByCommunityIdOrderByCreatedAtDesc(communityId)
                .stream().map(this::toVehicleResponse).toList();
    }

    @Transactional(readOnly = true)
    public List<ResidentVehicleResponse> getMyVehicles(Long userId) {
        return vehicleRepository.findByOwnerIdOrderByCreatedAtDesc(userId)
                .stream().map(this::toVehicleResponse).toList();
    }

    @Transactional
    public ResidentVehicleResponse registerVehicle(AppUser caller, ResidentVehicleRequest req) {
        Long communityId = requireCommunity(caller);

        if (vehicleRepository.findByCommunityIdAndNumberPlate(communityId, req.numberPlate().toUpperCase()).isPresent()) {
            throw new InvalidInputException("Vehicle " + req.numberPlate() + " is already registered in this community.");
        }

        ParkingSlot slot = req.parkingSlotId() == null ? null : requireSlotFor(caller, req.parkingSlotId(), communityId);

        ResidentVehicle vehicle = ResidentVehicle.builder()
                .community(caller.getCommunity())
                .owner(caller)
                .vehicleType(parseVehicleType(req.vehicleType()))
                .make(req.make())
                .model(req.model())
                .color(req.color())
                .numberPlate(req.numberPlate().toUpperCase())
                .parkingSlot(slot)
                .stickerNumber(req.stickerNumber())
                .primary(req.primary())
                .build();

        ResidentVehicle saved = vehicleRepository.save(vehicle);

        takeIfFree(slot, saved);

        return toVehicleResponse(saved);
    }

    @Transactional
    public ResidentVehicleResponse updateVehicle(AppUser caller, boolean managesParking, Long vehicleId,
                                                 ResidentVehicleRequest req) {
        ResidentVehicle vehicle = requireVehicle(caller, managesParking, vehicleId);

        vehicle.setVehicleType(parseVehicleType(req.vehicleType()));
        vehicle.setMake(req.make());
        vehicle.setModel(req.model());
        vehicle.setColor(req.color());
        vehicle.setNumberPlate(req.numberPlate().toUpperCase());
        vehicle.setStickerNumber(req.stickerNumber());
        vehicle.setPrimary(req.primary());

        ParkingSlot current = vehicle.getParkingSlot();
        if (!Objects.equals(current == null ? null : current.getId(), req.parkingSlotId())) {
            ParkingSlot next = req.parkingSlotId() == null ? null
                    : requireSlotFor(vehicle.getOwner(), req.parkingSlotId(), vehicle.getCommunity().getId());
            // The slot stays with its holder; only the vehicle leaves it.
            unlink(current, vehicle);
            vehicle.setParkingSlot(next);
            takeIfFree(next, vehicle);
        }

        return toVehicleResponse(vehicleRepository.save(vehicle));
    }

    @Transactional
    public void deleteVehicle(AppUser caller, boolean managesParking, Long vehicleId) {
        ResidentVehicle vehicle = requireVehicle(caller, managesParking, vehicleId);

        ParkingSlot slot = vehicle.getParkingSlot();
        if (slot != null && slot.getAssignedTo() != null
                && !slot.getAssignedTo().getId().equals(vehicle.getOwner().getId())) {
            unlink(slot, vehicle);
        } else if (slot != null) {
            slot.setStatus(ParkingSlot.SlotStatus.AVAILABLE);
            slot.setAssignedTo(null);
            slot.setVehicleId(null);
            slotRepository.save(slot);
        }

        vehicleRepository.delete(vehicle);
    }

    // ── Helpers ──────────────────────────────────────────────────────────

    /** A slot of the caller's own community; anything else is reported as not found. */
    private ParkingSlot requireSlot(Long slotId, Long communityId) {
        return slotRepository.findById(slotId)
                .filter(s -> s.getCommunity() != null && communityId.equals(s.getCommunity().getId()))
                .orElseThrow(() -> new ResourceNotFoundException("ParkingSlot", slotId));
    }

    /** For managing a slot: one of the caller's own society, or any for the platform administrator. */
    private ParkingSlot requireSlot(AppUser caller, Long slotId) {
        return slotRepository.findById(slotId)
                .filter(s -> s.getCommunity() != null && AccessRules.inSociety(caller, s.getCommunity().getId()))
                .orElseThrow(() -> new ResourceNotFoundException("ParkingSlot", slotId));
    }

    /** For parking a resident's vehicle: a slot they hold, or a free one their flat may still take. */
    private ParkingSlot requireSlotFor(AppUser owner, Long slotId, Long communityId) {
        ParkingSlot slot = requireSlot(slotId, communityId);
        if (slot.getAssignedTo() != null) {
            if (!slot.getAssignedTo().getId().equals(owner.getId())) {
                throw new InvalidInputException("Slot " + slot.getSlotNumber() + " is assigned to another resident.");
            }
            return slot;
        }
        if (slot.getStatus() != ParkingSlot.SlotStatus.AVAILABLE) {
            throw new InvalidInputException("Slot " + slot.getSlotNumber() + " is not available.");
        }
        assertWithinFlatLimit(slot.getCommunity().getParkingLimitPerFlat(),
                slotRepository.findByCommunityIdAndStatusOrderBySlotNumberAsc(communityId, ParkingSlot.SlotStatus.OCCUPIED),
                owner);
        return slot;
    }

    private void takeIfFree(ParkingSlot slot, ResidentVehicle vehicle) {
        if (slot != null && slot.getStatus() == ParkingSlot.SlotStatus.AVAILABLE) {
            slot.setStatus(ParkingSlot.SlotStatus.OCCUPIED);
            slot.setAssignedTo(vehicle.getOwner());
            slot.setVehicleId(vehicle.getId());
            slotRepository.save(slot);
        }
    }

    private void unlink(ParkingSlot slot, ResidentVehicle vehicle) {
        if (slot != null && vehicle.getId().equals(slot.getVehicleId())) {
            slot.setVehicleId(null);
            slotRepository.save(slot);
        }
    }

    /** A vehicle its owner may change, and so may whoever manages parking in its society. */
    private ResidentVehicle requireVehicle(AppUser caller, boolean managesParking, Long vehicleId) {
        ResidentVehicle vehicle = vehicleRepository.findById(vehicleId)
                .orElseThrow(() -> new ResourceNotFoundException("ResidentVehicle", vehicleId));
        if (vehicle.getOwner().getId().equals(caller.getId())) {
            return vehicle;
        }
        if (!AccessRules.inSociety(caller, vehicle.getCommunity().getId())) {
            throw new ResourceNotFoundException("ResidentVehicle", vehicleId);
        }
        if (!managesParking) {
            throw new UnauthorizedActionException("Only the vehicle's owner or a parking manager can change it.");
        }
        return vehicle;
    }

    private Long requireCommunity(AppUser caller) {
        if (caller.getCommunity() == null) {
            throw new InvalidInputException("User is not associated with any community.");
        }
        return caller.getCommunity().getId();
    }

    private ParkingSlot.SlotType parseSlotType(String raw) {
        if (raw == null || raw.isBlank()) return ParkingSlot.SlotType.COVERED;
        try { return ParkingSlot.SlotType.valueOf(raw.toUpperCase()); }
        catch (IllegalArgumentException e) { return ParkingSlot.SlotType.COVERED; }
    }

    private ResidentVehicle.VehicleType parseVehicleType(String raw) {
        if (raw == null || raw.isBlank()) return ResidentVehicle.VehicleType.CAR;
        try { return ResidentVehicle.VehicleType.valueOf(raw.toUpperCase()); }
        catch (IllegalArgumentException e) { return ResidentVehicle.VehicleType.CAR; }
    }

    private ParkingSlotResponse toSlotResponse(ParkingSlot slot) {
        ResidentVehicle linkedVehicle = null;
        if (slot.getVehicleId() != null) {
            linkedVehicle = vehicleRepository.findById(slot.getVehicleId()).orElse(null);
        }
        return ParkingSlotResponse.builder()
                .id(slot.getId())
                .slotNumber(slot.getSlotNumber())
                .zone(slot.getZone())
                .floor(slot.getFloor())
                .slotType(slot.getSlotType().name())
                .status(slot.getStatus().name())
                .assignedToId(slot.getAssignedTo() != null ? slot.getAssignedTo().getId() : null)
                .assignedToName(slot.getAssignedTo() != null ? slot.getAssignedTo().getFullName() : null)
                .vehicleId(slot.getVehicleId())
                .vehicleNumberPlate(linkedVehicle != null ? linkedVehicle.getNumberPlate() : null)
                .notes(slot.getNotes())
                .createdAt(slot.getCreatedAt())
                .build();
    }

    private ResidentVehicleResponse toVehicleResponse(ResidentVehicle v) {
        return ResidentVehicleResponse.builder()
                .id(v.getId())
                .ownerId(v.getOwner().getId())
                .ownerName(v.getOwner().getFullName())
                .vehicleType(v.getVehicleType().name())
                .make(v.getMake())
                .model(v.getModel())
                .color(v.getColor())
                .numberPlate(v.getNumberPlate())
                .parkingSlotId(v.getParkingSlot() != null ? v.getParkingSlot().getId() : null)
                .parkingSlotNumber(v.getParkingSlot() != null ? v.getParkingSlot().getSlotNumber() : null)
                .stickerNumber(v.getStickerNumber())
                .primary(v.isPrimary())
                .status(v.getStatus().name())
                .createdAt(v.getCreatedAt())
                .build();
    }
}
