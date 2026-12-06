package com.manacommunity.api.propertylisting;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.security.CommunityStaff;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Residents list a flat for rent, sale or PG; neighbours search by type, price, size and furnishing. */
@Service
@RequiredArgsConstructor
public class PropertyListingService {

    private static final Set<String> FURNISHING = Set.of("UNFURNISHED", "SEMI", "FULL");
    private static final int MOST_ACTIVE_PER_RESIDENT = 10;

    private final PropertyListingRepository listings;

    public record Input(String kind, String title, String description, BigDecimal price, BigDecimal deposit,
                        Integer bedrooms, Integer bathrooms, Integer areaSqft, String furnishing, String availableFrom,
                        List<String> imageUrls) {
    }

    public record Filter(String kind, BigDecimal minPrice, BigDecimal maxPrice, Integer minBedrooms, String furnishing,
                         LocalDate availableBy, String text) {
    }

    @Transactional
    public PropertyListing create(AppUser owner, Input input, LocalDate today) {
        Long communityId = communityOf(owner);
        long active = listings.findByCommunityIdAndOwnerIdOrderByCreatedAtDesc(communityId, owner.getId()).stream()
                .filter(l -> l.getStatus() == PropertyListing.Status.ACTIVE).count();
        if (active >= MOST_ACTIVE_PER_RESIDENT) {
            throw new InvalidInputException("You can have " + MOST_ACTIVE_PER_RESIDENT + " listings open at a time. Close one first.");
        }
        PropertyListing listing = PropertyListing.builder().communityId(communityId).ownerId(owner.getId())
                .ownerName(owner.getFullName()).flatLabel(flatLabel(owner)).status(PropertyListing.Status.ACTIVE)
                .createdAt(LocalDateTime.now()).build();
        apply(listing, input, today);
        return listings.save(listing);
    }

    @Transactional
    public PropertyListing update(AppUser user, Long id, Input input, LocalDate today) {
        PropertyListing listing = own(user, id);
        apply(listing, input, today);
        return listings.save(listing);
    }

    /** The owner, or the society office, takes a listing down. */
    @Transactional
    public PropertyListing close(AppUser user, Long id) {
        PropertyListing listing = inCommunity(user, id);
        if (!listing.getOwnerId().equals(user.getId()) && !CommunityStaff.is(user)) {
            throw new UnauthorizedActionException("Only the person who listed this, or the society office, can close it.");
        }
        listing.setStatus(PropertyListing.Status.CLOSED);
        return listings.save(listing);
    }

    @Transactional(readOnly = true)
    public List<PropertyListing> search(AppUser user, Filter filter) {
        Long communityId = communityOf(user);
        PropertyListing.Kind kind = filter.kind() == null || filter.kind().isBlank() ? null : kind(filter.kind());
        String text = filter.text() == null ? "" : filter.text().trim().toLowerCase(Locale.ROOT);
        String furnishing = filter.furnishing() == null || filter.furnishing().isBlank() ? null : filter.furnishing().trim().toUpperCase(Locale.ROOT);
        return listings.findByCommunityIdAndStatusOrderByCreatedAtDesc(communityId, PropertyListing.Status.ACTIVE).stream()
                .filter(l -> matches(l, kind, filter, furnishing, text)).toList();
    }

    @Transactional(readOnly = true)
    public List<PropertyListing> mine(AppUser user) {
        return listings.findByCommunityIdAndOwnerIdOrderByCreatedAtDesc(communityOf(user), user.getId());
    }

    static boolean matches(PropertyListing l, PropertyListing.Kind kind, Filter f, String furnishing, String text) {
        return (kind == null || l.getKind() == kind)
                && (f.minPrice() == null || l.getPrice().compareTo(f.minPrice()) >= 0)
                && (f.maxPrice() == null || l.getPrice().compareTo(f.maxPrice()) <= 0)
                && (f.minBedrooms() == null || (l.getBedrooms() != null && l.getBedrooms() >= f.minBedrooms()))
                && (furnishing == null || furnishing.equals(l.getFurnishing()))
                && (f.availableBy() == null || l.getAvailableFrom() == null || !l.getAvailableFrom().isAfter(f.availableBy()))
                && (text.isEmpty() || (l.getTitle() + " " + (l.getDescription() == null ? "" : l.getDescription())).toLowerCase(Locale.ROOT).contains(text));
    }

    private void apply(PropertyListing listing, Input in, LocalDate today) {
        listing.setKind(kind(in.kind()));
        if (in.title() == null || in.title().isBlank()) {
            throw new InvalidInputException("Give the listing a title.");
        }
        if (in.price() == null || in.price().signum() <= 0 || in.price().stripTrailingZeros().scale() > 2) {
            throw new InvalidInputException("Enter the price in rupees and paise, more than zero.");
        }
        if (in.deposit() != null && in.deposit().signum() < 0) {
            throw new InvalidInputException("The deposit cannot be negative.");
        }
        for (Integer count : new Integer[]{in.bedrooms(), in.bathrooms(), in.areaSqft()}) {
            if (count != null && (count < 0 || count > 100000)) {
                throw new InvalidInputException("Bedrooms, bathrooms and area must be sensible numbers.");
            }
        }
        String furnishing = in.furnishing() == null || in.furnishing().isBlank() ? null : in.furnishing().trim().toUpperCase(Locale.ROOT);
        if (furnishing != null && !FURNISHING.contains(furnishing)) {
            throw new InvalidInputException("Furnishing is UNFURNISHED, SEMI or FULL.");
        }
        LocalDate available = in.availableFrom() == null || in.availableFrom().isBlank() ? null : date(in.availableFrom());
        List<String> images = in.imageUrls() == null ? List.of() : in.imageUrls().stream().filter(u -> u != null && !u.isBlank()).map(String::trim).toList();
        if (images.size() > 8 || images.stream().anyMatch(u -> !(u.startsWith("https://") || u.startsWith("/")) || u.contains(" ") || u.contains("\n"))) {
            throw new InvalidInputException("Add up to 8 photos, uploaded to Mana.");
        }
        listing.setTitle(in.title().trim());
        listing.setDescription(in.description() == null || in.description().isBlank() ? null : in.description().trim());
        listing.setPrice(in.price());
        listing.setDeposit(in.deposit());
        listing.setBedrooms(in.bedrooms());
        listing.setBathrooms(in.bathrooms());
        listing.setAreaSqft(in.areaSqft());
        listing.setFurnishing(furnishing);
        listing.setAvailableFrom(available != null && available.isBefore(today) ? today : available);
        listing.setImageUrls(images.isEmpty() ? null : String.join("\n", images));
    }

    private PropertyListing own(AppUser user, Long id) {
        PropertyListing listing = inCommunity(user, id);
        if (!listing.getOwnerId().equals(user.getId())) {
            throw new UnauthorizedActionException("Only the person who listed this can change it.");
        }
        if (listing.getStatus() == PropertyListing.Status.CLOSED) {
            throw new InvalidInputException("This listing is closed.");
        }
        return listing;
    }

    private PropertyListing inCommunity(AppUser user, Long id) {
        Long communityId = communityOf(user);
        return listings.findById(id).filter(l -> communityId.equals(l.getCommunityId()))
                .orElseThrow(() -> new ResourceNotFoundException("PropertyListing", id));
    }

    private static PropertyListing.Kind kind(String value) {
        try {
            return PropertyListing.Kind.valueOf(value == null ? "" : value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new InvalidInputException("A listing is for RENT, SALE or PG.");
        }
    }

    private static String flatLabel(AppUser owner) {
        String tower = owner.getTower() == null ? "" : owner.getTower().trim();
        String flat = owner.getFlatNo() == null ? "" : owner.getFlatNo().trim();
        return (tower + " " + flat).trim().isEmpty() ? null : (tower + " " + flat).trim();
    }

    private static LocalDate date(String value) {
        try {
            return LocalDate.parse(value.trim());
        } catch (java.time.format.DateTimeParseException e) {
            throw new InvalidInputException("Give the date as yyyy-mm-dd.");
        }
    }

    private static Long communityOf(AppUser user) {
        if (user.getCommunity() == null) {
            throw new UnauthorizedActionException("You are not linked to a community");
        }
        return user.getCommunity().getId();
    }
}
