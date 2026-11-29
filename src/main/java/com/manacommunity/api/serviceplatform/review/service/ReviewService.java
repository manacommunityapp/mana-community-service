package com.manacommunity.api.serviceplatform.review.service;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.serviceplatform.entity.ServiceProvider;
import com.manacommunity.api.serviceplatform.entity.WorkOrder;
import com.manacommunity.api.serviceplatform.entity.enums.WorkOrderStatus;
import com.manacommunity.api.serviceplatform.repository.ServiceProviderRepository;
import com.manacommunity.api.serviceplatform.repository.WorkOrderRepository;
import com.manacommunity.api.serviceplatform.review.dto.CreateReviewRequest;
import com.manacommunity.api.serviceplatform.review.dto.ReviewResponse;
import com.manacommunity.api.serviceplatform.review.engine.ReviewEngine;
import com.manacommunity.api.serviceplatform.review.entity.ServiceReview;
import com.manacommunity.api.serviceplatform.review.repository.ServiceReviewRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class ReviewService {

    private final ServiceReviewRepository reviewRepository;
    private final WorkOrderRepository workOrderRepository;
    private final ServiceProviderRepository providerRepository;
    private final AppUserRepository userRepository;
    private final ReviewEngine engine;

    @Transactional
    public ReviewResponse createReview(CreateReviewRequest request) {
        if (!engine.validateRatingRange(request.getRating())) {
            throw new IllegalArgumentException("Rating must be between 1 and 5");
        }

        WorkOrder workOrder = workOrderRepository.findById(request.getWorkOrderId())
                .orElseThrow(() -> new ResourceNotFoundException("WorkOrder", request.getWorkOrderId()));

        if (workOrder.getStatus() != WorkOrderStatus.COMPLETED) {
            throw new IllegalStateException("Reviews can only be submitted for COMPLETED work orders");
        }

        if (workOrder.getServiceRequest() == null
                || workOrder.getServiceRequest().getRequester() == null
                || !workOrder.getServiceRequest().getRequester().getId().equals(request.getReviewerId())) {
            throw new UnauthorizedActionException("Only the service requester can review this work order");
        }

        if (workOrder.getProvider() != null
                && workOrder.getProvider().getUser() != null
                && workOrder.getProvider().getUser().getId().equals(request.getReviewerId())) {
            throw new UnauthorizedActionException("Providers cannot review their own work orders");
        }

        if (reviewRepository.findByWorkOrderId(workOrder.getId()).isPresent()) {
            throw new IllegalStateException("Work order has already been reviewed");
        }

        AppUser reviewer = userRepository.findById(request.getReviewerId())
                .orElseThrow(() -> new ResourceNotFoundException("AppUser", request.getReviewerId()));

        ServiceProvider provider = workOrder.getProvider();

        ServiceReview review = ServiceReview.builder()
                .workOrder(workOrder)
                .provider(provider)
                .reviewer(reviewer)
                .rating(request.getRating())
                .qualityRating(request.getQualityRating())
                .punctualityRating(request.getPunctualityRating())
                .behaviorRating(request.getBehaviorRating())
                .comment(request.getComment())
                .verifiedResident(true)
                .build();

        ServiceReview saved = reviewRepository.save(review);

        // Update provider cached rating
        Double avgRating = reviewRepository.calculateAverageRating(provider.getId());
        if (avgRating != null) {
            provider.setAvgRating(BigDecimal.valueOf(avgRating));
            providerRepository.save(provider);
        }

        return mapToResponse(saved);
    }

    @Transactional(readOnly = true)
    public List<ReviewResponse> getReviewsByProvider(Long providerId) {
        return reviewRepository.findByProviderId(providerId).stream()
                .map(this::mapToResponse)
                .collect(Collectors.toList());
    }

    @Transactional
    public ReviewResponse respondToReview(Long reviewId, String responseText) {
        return respondToReview(reviewId, null, responseText);
    }

    @Transactional
    public ReviewResponse respondToReview(Long reviewId, Long responderUserId, String responseText) {
        ServiceReview review = reviewRepository.findById(reviewId)
                .orElseThrow(() -> new ResourceNotFoundException("ServiceReview", reviewId));
        if (responderUserId != null) {
            if (review.getProvider() == null
                    || review.getProvider().getUser() == null
                    || !review.getProvider().getUser().getId().equals(responderUserId)) {
                throw new UnauthorizedActionException("Only the reviewed provider can respond to this review");
            }
        }
        review.setProviderResponse(responseText);
        review.setResponseAt(LocalDateTime.now());
        return mapToResponse(reviewRepository.save(review));
    }

    private ReviewResponse mapToResponse(ServiceReview r) {
        return ReviewResponse.builder()
                .id(r.getId())
                .workOrderId(r.getWorkOrder().getId())
                .providerId(r.getProvider().getId())
                .providerName(r.getProvider().getBusinessName())
                .reviewerId(r.getReviewer().getId())
                .reviewerName(r.getReviewer().getFullName())
                .rating(r.getRating())
                .qualityRating(r.getQualityRating())
                .punctualityRating(r.getPunctualityRating())
                .behaviorRating(r.getBehaviorRating())
                .comment(r.getComment())
                .providerResponse(r.getProviderResponse())
                .responseAt(r.getResponseAt())
                .verifiedResident(r.isVerifiedResident())
                .createdAt(r.getCreatedAt())
                .build();
    }
}
