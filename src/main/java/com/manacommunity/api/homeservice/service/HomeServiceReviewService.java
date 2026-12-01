package com.manacommunity.api.homeservice.service;

import com.manacommunity.api.homeservice.dto.HomeServiceReviewRequest;
import com.manacommunity.api.homeservice.model.entity.HomeServiceReviewEntity;
import com.manacommunity.api.homeservice.model.entity.HomeServiceWorkerEntity;
import com.manacommunity.api.homeservice.repository.HomeServiceReviewRepository;
import com.manacommunity.api.homeservice.repository.HomeServiceWorkerRepository;
import com.manacommunity.api.homeservice.repository.HomeServiceBookingRepository;
import com.manacommunity.api.homeservice.model.enums.HomeServiceBookingStatus;
import com.manacommunity.api.config.tenant.TenantContext;
import com.manacommunity.api.user.model.AppUser;
import org.springframework.security.access.AccessDeniedException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Service("homeServiceReviewService")
@RequiredArgsConstructor
public class HomeServiceReviewService {
    private final HomeServiceReviewRepository reviewRepository;
    private final HomeServiceWorkerRepository workerRepository;
    private final HomeServiceBookingRepository bookingRepository;

    @Transactional
    public HomeServiceReviewEntity submitReview(HomeServiceReviewRequest req, AppUser actor) {
        var booking = bookingRepository.findById(req.getBookingId())
                .orElseThrow(() -> new com.manacommunity.api.homeservice.exception.HomeServiceNotFoundException("Booking not found."));
        if (!String.valueOf(TenantContext.requireCommunityId()).equals(booking.getCommunityId())
                || !String.valueOf(actor.getId()).equals(booking.getResidentUserId())
                || booking.getStatus() != HomeServiceBookingStatus.COMPLETED
                || !booking.getWorkerId().equals(req.getRevieweeWorkerId())) {
            throw new AccessDeniedException("Only the resident can review the assigned worker after a completed booking.");
        }
        if (req.getRating() == null || req.getRating().compareTo(BigDecimal.ONE) < 0 || req.getRating().compareTo(BigDecimal.valueOf(5)) > 0) {
            throw new IllegalArgumentException("Rating must be between 1 and 5.");
        }
        String reviewerId = String.valueOf(actor.getId());
        if (reviewRepository.existsByBookingIdAndReviewerUserId(booking.getId(), reviewerId)) {
            throw new IllegalArgumentException("A review has already been submitted for this booking.");
        }
        HomeServiceReviewEntity review = HomeServiceReviewEntity.builder()
                .id(UUID.randomUUID().toString())
                .bookingId(req.getBookingId())
                .reviewerUserId(reviewerId)
                .reviewerName(actor.getName())
                .reviewerFlatInfo(actor.getFlatNo())
                .revieweeWorkerId(req.getRevieweeWorkerId())
                .rating(req.getRating())
                .workQuality(req.getWorkQuality())
                .punctuality(req.getPunctuality())
                .behaviour(req.getBehaviour())
                .reliability(req.getReliability())
                .reviewComment(req.getComment())
                .verifiedResident(true)
                .createdAt(LocalDateTime.now())
                .build();

        review = reviewRepository.save(review);

        List<HomeServiceReviewEntity> reviews = reviewRepository.findByRevieweeWorkerIdOrderByCreatedAtDesc(req.getRevieweeWorkerId());
        if (!reviews.isEmpty()) {
            double avg = reviews.stream().mapToDouble(r -> r.getRating().doubleValue()).average().orElse(5.0);
            workerRepository.findById(req.getRevieweeWorkerId()).ifPresent(worker -> {
                worker.setRating(BigDecimal.valueOf(avg).setScale(2, RoundingMode.HALF_UP));
                worker.setTotalReviews(reviews.size());
                workerRepository.save(worker);
            });
        }

        return review;
    }

    public List<HomeServiceReviewEntity> getReviewsForWorker(String workerId, String communityId) {
        Long activeCommunity = TenantContext.requireCommunityId();
        if (!String.valueOf(activeCommunity).equals(communityId)) throw new AccessDeniedException("Requested community does not match the active tenant.");
        var worker = workerRepository.findById(workerId)
                .orElseThrow(() -> new com.manacommunity.api.homeservice.exception.HomeServiceNotFoundException("Worker not found."));
        if (!communityId.equals(worker.getCommunityId())) throw new AccessDeniedException("Worker is outside the active community.");
        return reviewRepository.findByRevieweeWorkerIdOrderByCreatedAtDesc(workerId);
    }
}
