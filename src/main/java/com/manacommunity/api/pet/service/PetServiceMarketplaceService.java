package com.manacommunity.api.pet.service;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.pet.dto.PetServiceDtos.PetBookingDto;
import com.manacommunity.api.pet.dto.PetServiceDtos.PetBookingRequest;
import com.manacommunity.api.pet.dto.PetServiceDtos.PetServiceProviderDto;
import com.manacommunity.api.pet.entity.Pet;
import com.manacommunity.api.pet.entity.PetServiceBooking;
import com.manacommunity.api.pet.entity.PetServiceProvider;
import com.manacommunity.api.pet.repository.PetRepository;
import com.manacommunity.api.pet.repository.PetServiceBookingRepository;
import com.manacommunity.api.pet.repository.PetServiceProviderRepository;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

/**
 * Community pet service provider directory and booking workflow.
 */
@Service
@RequiredArgsConstructor
public class PetServiceMarketplaceService {

    private final PetServiceProviderRepository providerRepo;
    private final PetServiceBookingRepository bookingRepo;
    private final PetRepository petRepo;

    @Transactional(readOnly = true)
    public List<PetServiceProviderDto> listProviders(AppUser caller, String serviceType) {
        Long communityId = caller.getCommunity() != null ? caller.getCommunity().getId() : null;
        if (communityId == null) {
            return List.of();
        }
        String normalizedType = (serviceType == null || serviceType.isBlank() || "ALL".equalsIgnoreCase(serviceType.trim()))
                ? null
                : serviceType.trim();
        return providerRepo.findAvailableForCommunity(communityId, normalizedType)
                .stream()
                .map(this::toProviderDto)
                .toList();
    }

    @Transactional
    public PetBookingDto bookService(AppUser caller, Long providerId, PetBookingRequest req) {
        if (caller.getCommunity() == null) {
            throw new UnauthorizedActionException("You must belong to a community to book pet services.");
        }
        if (req == null || req.bookingDate() == null || req.timeSlot() == null || req.timeSlot().isBlank()) {
            throw new InvalidInputException("bookingDate and timeSlot are required.");
        }
        PetServiceProvider provider = providerRepo.findById(providerId)
                .orElseThrow(() -> new ResourceNotFoundException("PetServiceProvider", providerId));
        if (provider.getCommunity() != null
                && !provider.getCommunity().getId().equals(caller.getCommunity().getId())) {
            throw new UnauthorizedActionException("Provider belongs to another community.");
        }
        if (!provider.isAvailable()) {
            throw new InvalidInputException("Pet service provider is currently unavailable.");
        }

        Pet pet = null;
        if (req.petId() != null) {
            pet = petRepo.findById(req.petId())
                    .orElseThrow(() -> new ResourceNotFoundException("Pet", req.petId()));
            boolean sameOwner = pet.getOwner() != null && pet.getOwner().getId().equals(caller.getId());
            boolean sameCommunity = pet.getCommunity() != null
                    && pet.getCommunity().getId().equals(caller.getCommunity().getId());
            if (!sameOwner && !sameCommunity) {
                throw new UnauthorizedActionException("Pet belongs to another community.");
            }
        }

        String resolvedPetName = (req.petName() != null && !req.petName().isBlank())
                ? req.petName().trim()
                : (pet != null ? pet.getName() : "Pet");
        String resolvedUserName = (req.userName() != null && !req.userName().isBlank())
                ? req.userName().trim()
                : caller.getFullName();
        String resolvedTower = (req.tower() != null && !req.tower().isBlank())
                ? req.tower().trim()
                : "Main";
        String resolvedFlat = (req.flatNumber() != null && !req.flatNumber().isBlank())
                ? req.flatNumber().trim()
                : (caller.getFlatNo() != null ? caller.getFlatNo() : "N/A");

        PetServiceBooking booking = PetServiceBooking.builder()
                .community(caller.getCommunity())
                .user(caller)
                .provider(provider)
                .pet(pet)
                .petName(resolvedPetName)
                .serviceType(provider.getServiceType())
                .userName(resolvedUserName != null ? resolvedUserName : "Resident")
                .userPhone(req.userPhone() != null ? req.userPhone().trim() : caller.getPhone())
                .tower(resolvedTower)
                .flatNumber(resolvedFlat)
                .bookingDate(req.bookingDate().isBefore(LocalDate.now().minusDays(1))
                        ? LocalDate.now() : req.bookingDate())
                .timeSlot(req.timeSlot().trim())
                .notes(req.notes())
                .status("CONFIRMED")
                .amount(provider.getBasePrice())
                .build();

        return toBookingDto(bookingRepo.save(booking));
    }

    @Transactional(readOnly = true)
    public List<PetBookingDto> getMyBookings(AppUser caller) {
        return bookingRepo.findByUserIdOrderByCreatedAtDesc(caller.getId())
                .stream()
                .map(this::toBookingDto)
                .toList();
    }

    private PetServiceProviderDto toProviderDto(PetServiceProvider p) {
        return new PetServiceProviderDto(
                p.getId(),
                p.getName(),
                p.getServiceType(),
                p.getDescription(),
                p.getContactNumber(),
                p.getEmail(),
                p.getClinicOrAddress(),
                p.getPriceRange(),
                p.getBasePrice(),
                p.getRating(),
                p.getReviewCount(),
                p.getPhotoUrl(),
                p.isVerified(),
                p.isAvailable(),
                p.getAvailableHours()
        );
    }

    private PetBookingDto toBookingDto(PetServiceBooking b) {
        return new PetBookingDto(
                b.getId(),
                b.getProvider().getId(),
                b.getProvider().getName(),
                b.getServiceType(),
                b.getPet() != null ? b.getPet().getId() : null,
                b.getPetName(),
                b.getUserName(),
                b.getUserPhone(),
                b.getTower(),
                b.getFlatNumber(),
                b.getBookingDate().toString(),
                b.getTimeSlot(),
                b.getNotes(),
                b.getStatus(),
                b.getAmount(),
                b.getCreatedAt()
        );
    }
}
