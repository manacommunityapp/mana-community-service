package com.manacommunity.api.parking.controller;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.parking.entity.VehicleSticker;
import com.manacommunity.api.parking.repository.VehicleStickerRepository;
import com.manacommunity.api.security.CommunityStaff;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@RestController
@RequestMapping("/api/vehicles/stickers")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class VehicleStickerController {

    private static final Set<String> STATUSES = Set.of("ACTIVE", "EXPIRED", "LOST", "SURRENDERED");

    private final VehicleStickerRepository repository;
    private final AppUserRepository userRepository;
    private final LoggedInUserService loggedInUserService;

    public record IssueRequest(Long residentId, String stickerNumber, String vehicleNumber, String vehicleType,
                               String flatNumber, String color, LocalDate issuedDate, LocalDate expiryDate) {
    }

    public record StatusRequest(String status) {
    }

    @GetMapping
    @Transactional(readOnly = true)
    public List<Map<String, Object>> list(@AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = CommunityStaff.communityOf(user);
        List<VehicleSticker> stickers = CommunityStaff.is(user)
                ? repository.findByCommunityIdOrderByIdDesc(communityId)
                : repository.findByCommunityIdAndOwnerUserIdOrderByIdDesc(communityId, user.getId());
        return stickers.stream().map(this::view).toList();
    }

    @PostMapping
    @Transactional
    public ResponseEntity<Map<String, Object>> issue(@RequestBody IssueRequest request,
                                                     @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        CommunityStaff.require(user);
        Long communityId = CommunityStaff.communityOf(user);
        if (blank(request.stickerNumber()) || blank(request.vehicleNumber()) || blank(request.vehicleType())) {
            throw new InvalidInputException("Sticker number, vehicle number and vehicle type are required.");
        }
        if (repository.existsByStickerCode(request.stickerNumber().trim())) {
            throw new InvalidInputException("Sticker " + request.stickerNumber() + " has already been issued.");
        }
        AppUser owner = owner(request, communityId);

        VehicleSticker sticker = new VehicleSticker();
        sticker.setCommunityId(communityId);
        sticker.setStickerCode(request.stickerNumber().trim());
        sticker.setVehicleNumber(request.vehicleNumber().trim().toUpperCase());
        sticker.setVehicleType(request.vehicleType().trim().toUpperCase());
        sticker.setFlatNumber(!blank(request.flatNumber()) ? request.flatNumber().trim()
                : owner.getFlatNo() != null ? owner.getFlatNo() : "-");
        sticker.setOwnerUserId(owner.getId());
        sticker.setColor(request.color());
        sticker.setIssuedDate(request.issuedDate() != null ? request.issuedDate() : LocalDate.now());
        sticker.setExpiryDate(request.expiryDate());
        sticker.setStatus("ACTIVE");
        sticker.setActive(true);
        return ResponseEntity.status(HttpStatus.CREATED).body(view(repository.save(sticker)));
    }

    @PutMapping("/{id}/status")
    @Transactional
    public Map<String, Object> updateStatus(@PathVariable Long id, @RequestBody StatusRequest request,
                                            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        CommunityStaff.require(user);
        VehicleSticker sticker = find(id, CommunityStaff.communityOf(user));
        String status = request.status() == null ? "" : request.status().trim().toUpperCase();
        if (!STATUSES.contains(status)) {
            throw new InvalidInputException("Unknown sticker status: " + request.status());
        }
        sticker.setStatus(status);
        sticker.setActive("ACTIVE".equals(status));
        return view(repository.save(sticker));
    }

    @DeleteMapping("/{id}")
    @Transactional
    public ResponseEntity<Void> delete(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        CommunityStaff.require(user);
        repository.delete(find(id, CommunityStaff.communityOf(user)));
        return ResponseEntity.noContent().build();
    }

    private VehicleSticker find(Long id, Long communityId) {
        return repository.findById(id)
                .filter(s -> communityId.equals(s.getCommunityId()))
                .orElseThrow(() -> new ResourceNotFoundException("VehicleSticker", id));
    }

    /** The owner receives wrong-parking alerts, so it must be a real resident of this community. */
    private AppUser owner(IssueRequest request, Long communityId) {
        if (request.residentId() != null) {
            return userRepository.findById(request.residentId())
                    .filter(u -> u.getCommunity() != null && communityId.equals(u.getCommunity().getId()))
                    .orElseThrow(() -> new ResourceNotFoundException("Resident", request.residentId()));
        }
        if (!blank(request.flatNumber())) {
            return userRepository.findByCommunityIdAndFlatNoQuery(communityId, request.flatNumber().trim())
                    .stream().findFirst()
                    .orElseThrow(() -> new InvalidInputException("No resident is registered for flat " + request.flatNumber()));
        }
        throw new InvalidInputException("Choose the resident or flat that owns the vehicle.");
    }

    private Map<String, Object> view(VehicleSticker s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", s.getId());
        m.put("communityId", s.getCommunityId());
        m.put("stickerNumber", s.getStickerCode());
        m.put("residentId", s.getOwnerUserId());
        m.put("residentName", userRepository.findById(s.getOwnerUserId()).map(AppUser::getFullName).orElse(null));
        m.put("flatNumber", s.getFlatNumber());
        m.put("vehicleNumber", s.getVehicleNumber());
        m.put("vehicleType", s.getVehicleType());
        m.put("color", s.getColor());
        m.put("status", s.getStatus() != null ? s.getStatus() : Boolean.TRUE.equals(s.getActive()) ? "ACTIVE" : "EXPIRED");
        m.put("issuedDate", s.getIssuedDate());
        m.put("expiryDate", s.getExpiryDate());
        m.put("createdAt", s.getCreatedAt());
        return m;
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
