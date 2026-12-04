package com.manacommunity.api.homeservices.service;

import com.manacommunity.api.homeservices.entity.HomeServiceBooking;
import com.manacommunity.api.homeservices.entity.HomeServiceCategory;
import com.manacommunity.api.homeservices.entity.HomeServiceProvider;
import com.manacommunity.api.homeservices.repository.HomeServiceBookingRepository;
import com.manacommunity.api.homeservices.repository.HomeServiceCategoryRepository;
import com.manacommunity.api.homeservices.repository.HomeServiceProviderRepository;
import com.manacommunity.api.config.tenant.TenantContext;
import org.springframework.security.access.AccessDeniedException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

@Service
@RequiredArgsConstructor
public class HomeServiceMarketplaceService {

    private final HomeServiceCategoryRepository categoryRepository;
    private final HomeServiceProviderRepository providerRepository;
    private final HomeServiceBookingRepository bookingRepository;

    public List<HomeServiceCategory> getCategories() {
        return categoryRepository.findByIsActiveTrue();
    }

    public List<HomeServiceProvider> getProviders(Long communityId, Long categoryId) {
        requireCommunity(communityId);
        if (categoryId != null) {
            return providerRepository.findByCommunityIdAndCategoryIdAndIsAvailableTrue(communityId, categoryId);
        }
        return providerRepository.findByCommunityId(communityId);
    }

    public List<HomeServiceProvider> getProvidersByCategory(Long communityId, Long categoryId) {
        requireCommunity(communityId);
        return providerRepository.findByCommunityIdAndCategoryIdAndIsAvailableTrue(communityId, categoryId);
    }

    public HomeServiceProvider getProviderById(Long id, Long communityId) {
        requireCommunity(communityId);
        HomeServiceProvider provider = providerRepository.findById(id).orElseThrow(() -> new RuntimeException("Provider not found: " + id));
        if (!communityId.equals(provider.getCommunityId())) throw new AccessDeniedException("Provider is outside the active community.");
        return provider;
    }

    @Transactional
    public HomeServiceBooking bookService(Long communityId, Long residentUserId, Long providerId,
                                          LocalDate date, LocalTime time, String description, String flatNo) {
        requireCommunity(communityId);
        HomeServiceProvider provider = providerRepository.findById(providerId).orElseThrow(() -> new RuntimeException("Provider not found: " + providerId));
        if (!communityId.equals(provider.getCommunityId()) || !Boolean.TRUE.equals(provider.getIsAvailable()) || !Boolean.TRUE.equals(provider.getIsVerified())) throw new AccessDeniedException("Provider is unavailable for this community.");

        HomeServiceBooking booking = HomeServiceBooking.builder()
                .communityId(communityId)
                .residentUserId(residentUserId)
                .provider(provider)
                .flatNo(flatNo)
                .scheduledDate(date)
                .scheduledTime(time)
                .description(description)
                .status("REQUESTED")
                .paymentStatus("PENDING")
                .build();

        return bookingRepository.save(booking);
    }

    @Transactional
    public HomeServiceBooking updateBookingStatus(Long bookingId, String status, Long actorUserId, Long communityId, boolean administrator) {
        HomeServiceBooking booking = requireBooking(bookingId, communityId);
        if (!administrator) {
            HomeServiceProvider provider = booking.getProvider();
            boolean assignedProvider = provider != null && actorUserId != null && actorUserId.equals(provider.getUserId());
            boolean providerTransition = assignedProvider && List.of("CONFIRMED", "IN_PROGRESS", "REJECTED").contains(status);
            if (!providerTransition) throw new AccessDeniedException("Only the assigned provider or a community administrator can make this status transition.");
        }
        if (!List.of("REQUESTED", "CONFIRMED", "IN_PROGRESS", "COMPLETED", "CANCELLED", "REJECTED").contains(status)) throw new IllegalArgumentException("Invalid booking status.");
        booking.setStatus(status);
        booking.setUpdatedAt(LocalDateTime.now());
        if ("COMPLETED".equals(status)) {
            booking.setCompletedAt(LocalDateTime.now());
        }
        return bookingRepository.save(booking);
    }

    @Transactional
    public HomeServiceBooking completeBookingWithRating(Long bookingId, Long residentUserId, Long communityId,
                                                        Integer rating, String review) {
        HomeServiceBooking booking = requireBooking(bookingId, communityId);
        if (residentUserId == null || !residentUserId.equals(booking.getResidentUserId())) throw new AccessDeniedException("Only the resident who booked this service can submit completion feedback.");
        if (List.of("CANCELLED", "REJECTED").contains(booking.getStatus())) throw new IllegalStateException("Cancelled or rejected bookings cannot be completed.");
        if (rating == null || rating < 1 || rating > 5) throw new IllegalArgumentException("Rating must be between 1 and 5.");

        booking.setStatus("COMPLETED");
        booking.setResidentRating(rating);
        booking.setResidentReview(review);

        booking.setCompletedAt(LocalDateTime.now());
        booking.setUpdatedAt(LocalDateTime.now());

        // Update provider rolling average
        HomeServiceProvider provider = booking.getProvider();
        int oldCount = provider.getRatingCount();
        BigDecimal oldRating = provider.getRating();
        BigDecimal newRating = oldRating.multiply(BigDecimal.valueOf(oldCount))
                .add(BigDecimal.valueOf(rating))
                .divide(BigDecimal.valueOf(oldCount + 1), 2, RoundingMode.HALF_UP);
        provider.setRating(newRating);
        provider.setRatingCount(oldCount + 1);
        provider.setUpdatedAt(LocalDateTime.now());
        providerRepository.save(provider);

        return bookingRepository.save(booking);
    }

    @Transactional
    public HomeServiceBooking cancelBooking(Long bookingId, String reason, Long residentUserId, Long communityId) {
        HomeServiceBooking booking = requireBooking(bookingId, communityId);
        if (!residentUserId.equals(booking.getResidentUserId())) throw new AccessDeniedException("Only the resident who booked this service can cancel it.");
        if (!List.of("REQUESTED", "CONFIRMED").contains(booking.getStatus())) throw new IllegalStateException("This booking can no longer be cancelled.");
        booking.setStatus("CANCELLED");
        booking.setCancelledReason(reason);
        booking.setUpdatedAt(LocalDateTime.now());
        return bookingRepository.save(booking);
    }

    private void requireCommunity(Long requestedCommunityId) {
        Long activeCommunityId = TenantContext.getCommunityId();
        if (activeCommunityId == null || !activeCommunityId.equals(requestedCommunityId)) {
            throw new AccessDeniedException("Requested community does not match the active tenant.");
        }
    }

    private HomeServiceBooking requireBooking(Long bookingId, Long communityId) {
        requireCommunity(communityId);
        HomeServiceBooking booking = bookingRepository.findById(bookingId)
                .orElseThrow(() -> new RuntimeException("Booking not found: " + bookingId));
        if (!communityId.equals(booking.getCommunityId())) throw new AccessDeniedException("Booking is outside the active community.");
        if (booking.getProvider() == null || !communityId.equals(booking.getProvider().getCommunityId())) throw new AccessDeniedException("Booking provider is outside the active community.");
        return booking;
    }
    public List<HomeServiceBooking> getResidentBookings(Long communityId, Long residentUserId) {
        requireCommunity(communityId);
        return bookingRepository.findByCommunityIdAndResidentUserId(communityId, residentUserId);
    }

    public List<HomeServiceBooking> getAllBookings(Long communityId, String status) {
        requireCommunity(communityId);
        if (status != null && !status.isBlank()) {
            return bookingRepository.findByCommunityIdAndStatus(communityId, status);
        }
        return bookingRepository.findByCommunityId(communityId);
    }
}
