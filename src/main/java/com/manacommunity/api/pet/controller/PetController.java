package com.manacommunity.api.pet.controller;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.pet.dto.PetDto;
import com.manacommunity.api.pet.dto.PetServiceDtos.PetBookingDto;
import com.manacommunity.api.pet.dto.PetServiceDtos.PetBookingRequest;
import com.manacommunity.api.pet.dto.PetServiceDtos.PetServiceProviderDto;
import com.manacommunity.api.pet.entity.Pet;
import com.manacommunity.api.pet.repository.PetRepository;
import com.manacommunity.api.pet.service.PetServiceMarketplaceService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping({"/api/pets", "/pets"})
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class PetController {

    private final PetRepository petRepo;
    private final PetServiceMarketplaceService petServiceMarketplaceService;
    private final LoggedInUserService loggedInUserService;

    @GetMapping
    public ResponseEntity<List<PetDto>> getCommunityPets(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        if (user.getCommunity() == null) {
            return ResponseEntity.ok(List.of());
        }
        List<PetDto> pets = petRepo.findByCommunityIdAndStatusOrderByCreatedAtDesc(
                        user.getCommunity().getId(), "ACTIVE")
                .stream()
                .map(this::toDto)
                .toList();
        return ResponseEntity.ok(pets);
    }

    @GetMapping("/mine")
    public ResponseEntity<List<PetDto>> getMyPets(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(
                petRepo.findByOwnerIdOrderByCreatedAtDesc(user.getId())
                        .stream().map(this::toDto).toList());
    }

    @GetMapping("/services")
    public ResponseEntity<List<PetServiceProviderDto>> getPetServices(
            @RequestParam(required = false) String type,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(petServiceMarketplaceService.listProviders(user, type));
    }

    @PostMapping("/services/{providerId}/book")
    public ResponseEntity<PetBookingDto> bookPetService(
            @PathVariable Long providerId,
            @RequestBody PetBookingRequest body,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(petServiceMarketplaceService.bookService(user, providerId, body));
    }

    @GetMapping("/bookings/mine")
    public ResponseEntity<List<PetBookingDto>> getMyPetBookings(
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        return ResponseEntity.ok(petServiceMarketplaceService.getMyBookings(user));
    }

    @GetMapping("/{id}")
    public ResponseEntity<PetDto> getPet(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Pet pet = petRepo.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Pet", id));
        boolean isSuperAdmin = user.hasRole("SUPER_ADMIN");
        boolean isOwner = pet.getOwner() != null && pet.getOwner().getId().equals(user.getId());
        boolean isSameCommunity = pet.getCommunity() != null && user.getCommunity() != null
                && pet.getCommunity().getId().equals(user.getCommunity().getId());
        if (!isSuperAdmin && !isOwner && !isSameCommunity) {
            throw new ResourceNotFoundException("Pet", id);
        }
        return ResponseEntity.ok(toDto(pet));
    }

    @PostMapping
    public ResponseEntity<PetDto> registerPet(
            @RequestBody Map<String, Object> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        if (user.getCommunity() == null) {
            return ResponseEntity.badRequest().build();
        }
        Pet pet = Pet.builder()
                .community(user.getCommunity())
                .owner(user)
                .name(getString(body, "name", "Pet"))
                .species(getString(body, "species", "DOG"))
                .breed(getString(body, "breed", null))
                .gender(gender(body, null))
                .color(getString(body, "color", null))
                .ageMonths(ageMonths(body, null))
                .microchipId(getString(body, "microchipId", null))
                .imageUrl(getString(body, "imageUrl", null))
                .notes(getString(body, "notes", null))
                .vaccinated(Boolean.TRUE.equals(body.get("isVaccinated")))
                .status("ACTIVE")
                .registrationDate(LocalDate.now())
                .build();
        if (body.get("vaccineExpiryDate") instanceof String s && !s.isBlank()) {
            pet.setVaccineExpiryDate(LocalDate.parse(s));
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(toDto(petRepo.save(pet)));
    }

    @PutMapping("/{id}")
    public ResponseEntity<PetDto> updatePet(
            @PathVariable Long id,
            @RequestBody Map<String, Object> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Pet pet = petRepo.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Pet", id));
        if (!pet.getOwner().getId().equals(user.getId())) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        if (body.containsKey("name"))        pet.setName(getString(body, "name", pet.getName()));
        if (body.containsKey("species"))     pet.setSpecies(getString(body, "species", pet.getSpecies()));
        if (body.containsKey("breed"))       pet.setBreed(getString(body, "breed", pet.getBreed()));
        if (body.containsKey("gender"))      pet.setGender(gender(body, pet.getGender()));
        if (body.containsKey("color"))       pet.setColor(getString(body, "color", pet.getColor()));
        if (body.containsKey("ageMonths"))   pet.setAgeMonths(ageMonths(body, pet.getAgeMonths()));
        if (body.containsKey("microchipId")) pet.setMicrochipId(getString(body, "microchipId", pet.getMicrochipId()));
        if (body.containsKey("imageUrl"))    pet.setImageUrl(getString(body, "imageUrl", pet.getImageUrl()));
        if (body.containsKey("notes"))       pet.setNotes(getString(body, "notes", pet.getNotes()));
        if (body.containsKey("isVaccinated")) pet.setVaccinated(Boolean.TRUE.equals(body.get("isVaccinated")));
        if (body.containsKey("status"))      pet.setStatus(getString(body, "status", pet.getStatus()));
        return ResponseEntity.ok(toDto(petRepo.save(pet)));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deletePet(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Pet pet = petRepo.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Pet", id));
        if (!pet.getOwner().getId().equals(user.getId())) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        pet.setStatus("INACTIVE");
        petRepo.save(pet);
        return ResponseEntity.noContent().build();
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private PetDto toDto(Pet p) {
        return PetDto.builder()
                .id(p.getId())
                .name(p.getName())
                .species(p.getSpecies())
                .breed(p.getBreed())
                .gender(p.getGender())
                .color(p.getColor())
                .ageMonths(p.getAgeMonths())
                .weightKg(p.getWeightKg())
                .microchipId(p.getMicrochipId())
                .isVaccinated(p.isVaccinated())
                .vaccineExpiryDate(p.getVaccineExpiryDate())
                .registrationDate(p.getRegistrationDate())
                .status(p.getStatus())
                .imageUrl(p.getImageUrl())
                .ownerName(p.getOwner().getFullName())
                .ownerFlat(p.getOwner().getFlatNo())
                .communityId(p.getCommunity() != null ? p.getCommunity().getId() : null)
                .build();
    }

    /** The age in months, from a number or a numeric string; refused if it is not a sensible age. */
    private Integer ageMonths(Map<String, Object> body, Integer fallback) {
        Object value = body.get("ageMonths");
        if (value == null || (value instanceof String text && text.isBlank())) {
            return fallback;
        }
        int months;
        try {
            months = value instanceof Number number ? number.intValue() : Integer.parseInt(value.toString().trim());
        } catch (NumberFormatException e) {
            throw new com.manacommunity.api.exception.InvalidInputException("The pet's age must be a whole number of months.");
        }
        if (months < 0 || months > 600) {
            throw new com.manacommunity.api.exception.InvalidInputException("The pet's age must be between 0 and 600 months.");
        }
        return months;
    }

    private String gender(Map<String, Object> body, String fallback) {
        Object value = body.get("gender");
        if (!(value instanceof String s) || s.isBlank()) {
            return fallback;
        }
        String upper = s.trim().toUpperCase();
        if (!upper.equals("MALE") && !upper.equals("FEMALE") && !upper.equals("UNKNOWN")) {
            throw new com.manacommunity.api.exception.InvalidInputException("Gender is MALE, FEMALE or UNKNOWN.");
        }
        return upper;
    }

    private String getString(Map<String, Object> body, String key, String fallback) {
        Object val = body.get(key);
        return val instanceof String s ? s : fallback;
    }
}
