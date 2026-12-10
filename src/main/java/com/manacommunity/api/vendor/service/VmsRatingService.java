package com.manacommunity.api.vendor.service;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.identity.portability.entity.CommunityFederationLink;
import com.manacommunity.api.identity.portability.repository.CommunityFederationLinkRepository;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.vendor.dto.FederatedVendorRatingsResponse;
import com.manacommunity.api.vendor.dto.RatingRequest;
import com.manacommunity.api.vendor.dto.RatingResponse;
import com.manacommunity.api.vendor.entity.*;
import com.manacommunity.api.vendor.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class VmsRatingService {

    private static final List<String> FEDERATED_RATING_LINK_TYPES = List.of("VENDOR_RATINGS", "FULL");

    private final VmsRatingRepository ratingRepo;
    private final VmsVendorRepository vendorRepo;
    private final VmsVendorPerformanceRepository performanceRepo;

    @Autowired(required = false)
    private VmsBookingRepository bookingRepo;

    @Autowired(required = false)
    private CommunityFederationLinkRepository federationLinkRepo;

    public void setFederationLinkRepo(CommunityFederationLinkRepository federationLinkRepo) {
        this.federationLinkRepo = federationLinkRepo;
    }

    @Transactional(readOnly = true)
    public Page<RatingResponse> getVendorRatings(Long vendorId, Long communityId, Pageable pageable) {
        vendorRepo.findByIdAndCommunityId(vendorId, communityId)
                .orElseThrow(() -> new ResourceNotFoundException("Vendor", vendorId));
        return ratingRepo.findByVendorIdAndStatus(vendorId, "PUBLISHED", pageable)
                .map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public FederatedVendorRatingsResponse getFederatedVendorRatings(Long vendorId, Long callerCommunityId, Pageable pageable) {
        VmsVendor vendor = vendorRepo.findById(vendorId)
                .orElseThrow(() -> new ResourceNotFoundException("Vendor", vendorId));

        Set<Long> allowedCommunities = new LinkedHashSet<>();
        if (callerCommunityId != null) {
            allowedCommunities.add(callerCommunityId);
            if (federationLinkRepo != null) {
                for (CommunityFederationLink link : federationLinkRepo.findActiveByCommunityAndLinkTypes(
                        callerCommunityId, FEDERATED_RATING_LINK_TYPES)) {
                    Long partner = callerCommunityId.equals(link.getCommunityIdA())
                            ? link.getCommunityIdB() : link.getCommunityIdA();
                    if (partner != null) allowedCommunities.add(partner);
                }
            }
        }

        Long vendorCommunityId = vendor.getCommunity() != null ? vendor.getCommunity().getId() : null;
        if (vendorCommunityId == null || !allowedCommunities.contains(vendorCommunityId)) {
            throw new ResourceNotFoundException("Vendor", vendorId);
        }

        Set<Long> matchingVendorIds = new LinkedHashSet<>();
        matchingVendorIds.add(vendorId);
        if (vendor.getGstNumber() != null && !vendor.getGstNumber().isBlank()) {
            vendorRepo.findByGstNumberAndCommunityIdIn(vendor.getGstNumber(), allowedCommunities)
                    .forEach(v -> matchingVendorIds.add(v.getId()));
        }
        if (vendor.getUser() != null && vendor.getUser().getId() != null) {
            vendorRepo.findByUserIdAndCommunityIdIn(vendor.getUser().getId(), allowedCommunities)
                    .forEach(v -> matchingVendorIds.add(v.getId()));
        }

        Page<RatingResponse> page = ratingRepo
                .findPublishedByVendorIdsAndCommunityIds(matchingVendorIds, allowedCommunities, pageable)
                .map(this::toResponse);
        BigDecimal avg = ratingRepo.findAverageRatingAcrossVendorsAndCommunities(matchingVendorIds, allowedCommunities);
        long total = ratingRepo.countPublishedAcrossVendorsAndCommunities(matchingVendorIds, allowedCommunities);

        return FederatedVendorRatingsResponse.builder()
                .vendorId(vendorId)
                .businessName(vendor.getBusinessName())
                .vendorCommunityId(vendorCommunityId)
                .includedCommunityIds(allowedCommunities)
                .aggregatedAverageRating(avg != null ? avg.setScale(2, RoundingMode.HALF_UP) : BigDecimal.ZERO)
                .totalRatings(total)
                .ratings(page)
                .build();
    }

    @Transactional
    public RatingResponse submitRating(RatingRequest req, AppUser user, Community community) {
        VmsVendor vendor = vendorRepo.findById(req.getVendorId())
                .orElseThrow(() -> new ResourceNotFoundException("Vendor", req.getVendorId()));

        if (vendor.getUser() != null && Objects.equals(vendor.getUser().getId(), user.getId())) {
            throw new UnauthorizedActionException("Vendors cannot rate themselves");
        }

        VmsBooking verifiedBooking = null;
        if (bookingRepo != null) {
            if (req.getBookingId() == null) {
                throw new IllegalArgumentException("A completed bookingId is required to submit a vendor rating");
            }
            verifiedBooking = bookingRepo.findById(req.getBookingId())
                    .orElseThrow(() -> new ResourceNotFoundException("Booking", req.getBookingId()));
            if (verifiedBooking.getResident() == null || !Objects.equals(verifiedBooking.getResident().getId(), user.getId())) {
                throw new UnauthorizedActionException("Only the resident who booked this service can rate it");
            }
            if (verifiedBooking.getVendor() == null || !Objects.equals(verifiedBooking.getVendor().getId(), vendor.getId())) {
                throw new IllegalArgumentException("Booking does not belong to the specified vendor");
            }
            if (verifiedBooking.getStatus() != VmsBooking.BookingStatus.COMPLETED) {
                throw new IllegalStateException("Vendor rating is allowed only after booking completion");
            }
        }

        if (req.getBookingId() != null) {
            ratingRepo.findByVendorIdAndUserIdAndBookingId(req.getVendorId(), user.getId(), req.getBookingId())
                    .ifPresent(existing -> { throw new IllegalStateException("Already rated this booking"); });
        }

        VmsRating rating = VmsRating.builder()
                .vendor(vendor)
                .user(user)
                .booking(verifiedBooking)
                .overallRating(req.getOverallRating())
                .comment(req.getComment())
                .isAnonymous(req.getIsAnonymous() != null ? req.getIsAnonymous() : false)
                .community(community)
                .build();

        VmsRating saved = ratingRepo.save(rating);
        updateVendorRatingStats(vendor);
        return toResponse(saved);
    }

    @Transactional
    public RatingResponse replyToRating(Long ratingId, String reply, AppUser user) {
        VmsVendor vendor = vendorRepo.findByUserIdAndCommunityId(user.getId(), user.getCommunity().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Vendor", "userId", user.getId().toString()));
        VmsRating rating = ratingRepo.findByIdAndVendorId(ratingId, vendor.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Vendor rating", ratingId));
        rating.setVendorReply(reply);
        rating.setVendorRepliedAt(java.time.LocalDateTime.now());
        return toResponse(ratingRepo.save(rating));
    }

    @Transactional
    public RatingResponse moderate(Long ratingId, String moderationStatus, Long communityId) {
        VmsRating rating = ratingRepo.findById(ratingId)
                .orElseThrow(() -> new ResourceNotFoundException("Vendor rating", ratingId));
        if (!rating.getCommunity().getId().equals(communityId)) throw new ResourceNotFoundException("Vendor rating", ratingId);
        String normalized = moderationStatus == null ? "" : moderationStatus.toUpperCase();
        rating.setStatus(switch (normalized) {
            case "APPROVED", "PUBLISHED" -> "PUBLISHED";
            case "REJECTED", "HIDDEN" -> "HIDDEN";
            case "FLAGGED" -> "FLAGGED";
            default -> throw new IllegalArgumentException("Unsupported moderation status: " + moderationStatus);
        });
        VmsRating saved = ratingRepo.save(rating);
        updateVendorRatingStats(saved.getVendor());
        return toResponse(saved);
    }

    @Transactional
    public void report(Long ratingId, String reason, AppUser user) {
        VmsRating rating = ratingRepo.findById(ratingId)
                .orElseThrow(() -> new ResourceNotFoundException("Vendor rating", ratingId));
        if (!rating.getCommunity().getId().equals(user.getCommunity().getId())) throw new ResourceNotFoundException("Vendor rating", ratingId);
        rating.setReported(true);
        rating.setReportReason(reason);
        ratingRepo.save(rating);
    }

    private void updateVendorRatingStats(VmsVendor vendor) {
        BigDecimal avgRating = ratingRepo.findAverageRatingByVendorId(vendor.getId());
        long totalRatings = ratingRepo.countByVendorIdAndStatus(vendor.getId(), "PUBLISHED");
        vendor.setAverageRating(avgRating != null ? avgRating : BigDecimal.ZERO);
        vendor.setTotalRatings((int) totalRatings);
        vendorRepo.save(vendor);
    }

    private RatingResponse toResponse(VmsRating r) {
        return RatingResponse.builder()
                .id(r.getId())
                .vendorId(r.getVendor().getId())
                .communityId(r.getCommunity() != null ? r.getCommunity().getId() : null)
                .communityName(r.getCommunity() != null ? r.getCommunity().getName() : null)
                .user(r.getIsAnonymous() ? null : RatingResponse.UserRef.builder()
                        .id(r.getUser().getId())
                        .fullName(r.getUser().getFullName())
                        .build())
                .bookingId(r.getBooking() != null ? r.getBooking().getId() : null)
                .overallRating(r.getOverallRating())
                .comment(r.getComment())
                .reply(r.getVendorReply())
                .repliedAt(r.getVendorRepliedAt())
                .reported(r.getReported())
                .reportReason(r.getReportReason())
                .isAnonymous(r.getIsAnonymous())
                .status(r.getStatus())
                .createdAt(r.getCreatedAt())
                .build();
    }
}
