package com.manacommunity.api.homeservices.service;

import com.manacommunity.api.homeservices.entity.HsBooking;
import com.manacommunity.api.homeservices.entity.HsBookingRating;
import com.manacommunity.api.homeservices.repository.HsBookingRatingRepository;
import com.manacommunity.api.homeservices.repository.HsBookingRepository;
import com.manacommunity.api.homeservices.repository.HsWorkerRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class HsRatingService {

    private final HsBookingRatingRepository ratingRepo;
    private final HsWorkerService workerService;

    @Autowired(required = false)
    private HsBookingRepository bookingRepo;

    @Autowired(required = false)
    private HsWorkerRepository workerRepo;

    @Transactional
    public HsBookingRating rate(HsBookingRating rating) {
        if (rating.getOverall() == null || rating.getOverall() < 1 || rating.getOverall() > 5)
            throw new IllegalArgumentException("Rating must be 1-5");
        if (rating.getBookingId() == null)
            throw new IllegalArgumentException("Booking ID is required");

        if (bookingRepo != null) {
            HsBooking booking = bookingRepo.findById(rating.getBookingId())
                    .orElseThrow(() -> new IllegalArgumentException("Booking not found"));
            if (rating.getUserId() == null || !Objects.equals(booking.getUserId(), rating.getUserId())) {
                throw new IllegalStateException("Only the customer who created the booking can submit a rating");
            }
            String status = booking.getStatus() != null ? booking.getStatus().toUpperCase() : "";
            if (!"COMPLETED".equals(status) && !"WORK_DONE".equals(status)) {
                throw new IllegalStateException("Booking must be completed before rating");
            }
            if (booking.getWorkerId() != null) {
                rating.setWorkerId(booking.getWorkerId());
            }
        }

        if (workerRepo != null && rating.getWorkerId() != null && rating.getUserId() != null) {
            workerRepo.findById(rating.getWorkerId()).ifPresent(worker -> {
                if (Objects.equals(worker.getUserId(), rating.getUserId())) {
                    throw new IllegalStateException("Workers cannot rate their own bookings");
                }
            });
        }

        if (ratingRepo.findByBookingId(rating.getBookingId()).isPresent())
            throw new IllegalStateException("Booking already rated");
        HsBookingRating saved = ratingRepo.save(rating);
        workerService.refreshWorkerRating(rating.getWorkerId());
        return saved;
    }

    public List<HsBookingRating> workerRatings(Long workerId) {
        return ratingRepo.findByWorkerId(workerId);
    }
}
