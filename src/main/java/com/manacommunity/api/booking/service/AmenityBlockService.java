package com.manacommunity.api.booking.service;

import com.manacommunity.api.booking.entity.AmenityBlock;
import com.manacommunity.api.booking.entity.Resource;
import com.manacommunity.api.booking.repository.AmenityBlockRepository;
import com.manacommunity.api.booking.repository.ResourceRepository;
import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** The office's list of residents and flats who may not book amenities, for a time or until it lifts the block. */
@Service
@RequiredArgsConstructor
public class AmenityBlockService {

    private static final List<String> OFFICE = List.of("SUPER_ADMIN", "ADMIN", "COMMUNITY_ADMIN", "ESTATE_MANAGER",
            "FACILITY_MANAGER", "AMENITY_MANAGER");

    private final AmenityBlockRepository blocks;
    private final AppUserRepository users;
    private final ResourceRepository resources;

    public record Input(Long residentId, Boolean wholeFlat, Long resourceId, String reason, String until) {
    }

    public static boolean isOffice(AppUser user) {
        return OFFICE.stream().anyMatch(user::hasRole);
    }

    @Transactional
    public AmenityBlock block(AppUser office, Input input, LocalDate today) {
        Long communityId = requireOffice(office);
        if (input.reason() == null || input.reason().isBlank()) {
            throw new InvalidInputException("Say why they are blocked; they are shown the reason.");
        }
        AppUser resident = users.findById(input.residentId() == null ? -1L : input.residentId())
                .filter(u -> u.getCommunity() != null && communityId.equals(u.getCommunity().getId()))
                .orElseThrow(() -> new ResourceNotFoundException("Resident", input.residentId()));
        LocalDate until = input.until() == null || input.until().isBlank() ? null : date(input.until());
        if (until != null && until.isBefore(today)) {
            throw new InvalidInputException("The block cannot end in the past.");
        }
        Resource resource = null;
        if (input.resourceId() != null) {
            resource = resources.findById(input.resourceId())
                    .filter(r -> r.getCommunity() != null && communityId.equals(r.getCommunity().getId()))
                    .orElseThrow(() -> new ResourceNotFoundException("Resource", input.resourceId()));
        }
        return blocks.save(AmenityBlock.builder().communityId(communityId).residentId(resident.getId())
                .residentName(resident.getFullName()).flatNo(resident.getFlatNo()).tower(resident.getTower())
                .wholeFlat(Boolean.TRUE.equals(input.wholeFlat())).resourceId(resource == null ? null : resource.getId())
                .resourceName(resource == null ? null : resource.getName()).reason(input.reason().trim())
                .blockedUntil(until).createdBy(office.getFullName()).createdAt(LocalDateTime.now()).build());
    }

    @Transactional
    public AmenityBlock lift(AppUser office, Long id) {
        Long communityId = requireOffice(office);
        AmenityBlock block = blocks.findById(id).filter(b -> communityId.equals(b.getCommunityId()))
                .orElseThrow(() -> new ResourceNotFoundException("AmenityBlock", id));
        if (block.getLiftedAt() != null) {
            throw new InvalidInputException("This block was already lifted.");
        }
        block.setLiftedAt(LocalDateTime.now());
        block.setLiftedBy(office.getFullName());
        return blocks.save(block);
    }

    @Transactional(readOnly = true)
    public List<AmenityBlock> list(AppUser office) {
        return blocks.findByCommunityIdOrderByCreatedAtDesc(requireOffice(office));
    }

    /** Called before a booking is made: refuses with the reason if the booker or their flat is blocked. */
    @Transactional(readOnly = true)
    public void requireNotBlocked(AppUser booker, Resource resource, LocalDate today) {
        if (booker == null || booker.getCommunity() == null) {
            return;
        }
        for (AmenityBlock b : blocks.findByCommunityIdAndLiftedAtIsNull(booker.getCommunity().getId())) {
            if (applies(b, booker, resource.getId(), today)) {
                throw new IllegalStateException("You cannot book " + resource.getName() + ": " + b.getReason()
                        + (b.getBlockedUntil() == null ? "." : " (until " + b.getBlockedUntil() + ")."));
            }
        }
    }

    static boolean applies(AmenityBlock block, AppUser booker, Long resourceId, LocalDate today) {
        if (block.getBlockedUntil() != null && block.getBlockedUntil().isBefore(today)) {
            return false;
        }
        if (block.getResourceId() != null && !block.getResourceId().equals(resourceId)) {
            return false;
        }
        if (block.getResidentId().equals(booker.getId())) {
            return true;
        }
        return block.isWholeFlat() && same(block.getFlatNo(), booker.getFlatNo()) && same(block.getTower(), booker.getTower());
    }

    private static boolean same(String a, String b) {
        String left = a == null ? "" : a.trim();
        String right = b == null ? "" : b.trim();
        return !left.isEmpty() && left.equalsIgnoreCase(right) || left.isEmpty() && right.isEmpty();
    }

    private static Long requireOffice(AppUser user) {
        if (!isOffice(user)) {
            throw new UnauthorizedActionException("Only the society office can do this.");
        }
        if (user.getCommunity() == null) {
            throw new UnauthorizedActionException("You are not linked to a community");
        }
        return user.getCommunity().getId();
    }

    private static LocalDate date(String value) {
        try {
            return LocalDate.parse(value.trim());
        } catch (java.time.format.DateTimeParseException e) {
            throw new InvalidInputException("Give the date as yyyy-mm-dd.");
        }
    }
}
