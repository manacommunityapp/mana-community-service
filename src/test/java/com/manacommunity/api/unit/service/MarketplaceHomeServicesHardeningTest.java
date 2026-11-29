package com.manacommunity.api.unit.service;

import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.homeservices.entity.HsBooking;
import com.manacommunity.api.homeservices.entity.HsBookingRating;
import com.manacommunity.api.homeservices.entity.HsWorker;
import com.manacommunity.api.homeservices.entity.HsWorkerAvailability;
import com.manacommunity.api.homeservices.entity.HsWorkerSkill;
import com.manacommunity.api.homeservices.repository.HsBookingRatingRepository;
import com.manacommunity.api.homeservices.repository.HsBookingRepository;
import com.manacommunity.api.homeservices.repository.HsWorkerAvailabilityRepository;
import com.manacommunity.api.homeservices.repository.HsWorkerRepository;
import com.manacommunity.api.homeservices.repository.HsWorkerSkillRepository;
import com.manacommunity.api.homeservices.service.HsBookingService;
import com.manacommunity.api.homeservices.service.HsRatingService;
import com.manacommunity.api.homeservices.service.HsWorkerService;
import com.manacommunity.api.homeservices.service.SlotContentionPricingService;
import com.manacommunity.api.marketplace.dto.MarketReviewRequest;
import com.manacommunity.api.marketplace.dto.MarketReviewResponse;
import com.manacommunity.api.marketplace.entity.MarketListing;
import com.manacommunity.api.marketplace.entity.MarketReview;
import com.manacommunity.api.marketplace.repository.MarketListingRepository;
import com.manacommunity.api.marketplace.repository.MarketOrderRepository;
import com.manacommunity.api.marketplace.repository.MarketReviewRepository;
import com.manacommunity.api.marketplace.service.MarketReviewService;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.privacy.PiiMaskingService;
import com.manacommunity.api.security.AuditService;
import com.manacommunity.api.serviceplatform.dto.request.CreateOfferingRequest;
import com.manacommunity.api.serviceplatform.dto.request.RegisterProviderRequest;
import com.manacommunity.api.serviceplatform.dto.response.ServiceOfferingResponse;
import com.manacommunity.api.serviceplatform.dto.response.ServiceProviderResponse;
import com.manacommunity.api.serviceplatform.dto.response.ServiceRequestResponse;
import com.manacommunity.api.serviceplatform.entity.ProviderServiceOffering;
import com.manacommunity.api.serviceplatform.entity.ServiceCategory;
import com.manacommunity.api.serviceplatform.entity.ServiceDomain;
import com.manacommunity.api.serviceplatform.entity.ServiceProvider;
import com.manacommunity.api.serviceplatform.entity.ServiceRequest;
import com.manacommunity.api.serviceplatform.entity.WorkOrder;
import com.manacommunity.api.serviceplatform.entity.enums.PricingUnit;
import com.manacommunity.api.serviceplatform.entity.enums.ServiceRequestStatus;
import com.manacommunity.api.serviceplatform.entity.enums.VerificationStatus;
import com.manacommunity.api.serviceplatform.entity.enums.WorkOrderStatus;
import com.manacommunity.api.serviceplatform.recommendation.engine.RecommendationEngine;
import com.manacommunity.api.serviceplatform.repository.ProviderServiceOfferingRepository;
import com.manacommunity.api.serviceplatform.repository.ServiceCategoryRepository;
import com.manacommunity.api.serviceplatform.repository.ServiceProviderRepository;
import com.manacommunity.api.serviceplatform.repository.ServiceRequestRepository;
import com.manacommunity.api.serviceplatform.repository.WorkOrderRepository;
import com.manacommunity.api.serviceplatform.review.dto.CreateReviewRequest;
import com.manacommunity.api.serviceplatform.review.dto.ReviewResponse;
import com.manacommunity.api.serviceplatform.review.engine.ReviewEngine;
import com.manacommunity.api.serviceplatform.review.entity.ServiceReview;
import com.manacommunity.api.serviceplatform.review.repository.ServiceReviewRepository;
import com.manacommunity.api.serviceplatform.review.service.ReviewService;
import com.manacommunity.api.serviceplatform.scheduling.dto.AvailableSlotDto;
import com.manacommunity.api.serviceplatform.scheduling.engine.SchedulingEngine;
import com.manacommunity.api.serviceplatform.service.ServiceProviderService;
import com.manacommunity.api.serviceplatform.service.ServiceRequestService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.vendor.dto.RatingRequest;
import com.manacommunity.api.vendor.dto.RatingResponse;
import com.manacommunity.api.vendor.entity.VmsBooking;
import com.manacommunity.api.vendor.entity.VmsRating;
import com.manacommunity.api.vendor.entity.VmsVendor;
import com.manacommunity.api.vendor.repository.VmsBookingRepository;
import com.manacommunity.api.vendor.repository.VmsRatingRepository;
import com.manacommunity.api.vendor.repository.VmsVendorPerformanceRepository;
import com.manacommunity.api.vendor.repository.VmsVendorRepository;
import com.manacommunity.api.vendor.service.VmsRatingService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Marketplace, Home Services & Service Platform Hardening Tests")
class MarketplaceHomeServicesHardeningTest {

    private static AppUser user(long id, String name, long communityId) {
        Community c = new Community();
        c.setId(communityId);
        AppUser u = new AppUser();
        u.setId(id);
        u.setFullName(name);
        u.setCommunity(c);
        return u;
    }

    private static Community community(long id) {
        Community c = new Community();
        c.setId(id);
        return c;
    }

    @Nested
    @DisplayName("1. Anti-Manipulation Rating & Review Guards")
    class RatingAntiManipulationTests {

        @Mock ServiceReviewRepository serviceReviewRepository;
        @Mock WorkOrderRepository workOrderRepository;
        @Mock ServiceProviderRepository providerRepository;
        @Mock AppUserRepository userRepository;

        @Mock HsBookingRatingRepository hsRatingRepository;
        @Mock HsBookingRepository hsBookingRepository;
        @Mock HsWorkerRepository hsWorkerRepository;
        @Mock HsWorkerService hsWorkerService;

        @Mock VmsRatingRepository vmsRatingRepository;
        @Mock VmsVendorRepository vmsVendorRepository;
        @Mock VmsVendorPerformanceRepository vmsPerformanceRepository;
        @Mock VmsBookingRepository vmsBookingRepository;

        @Mock MarketReviewRepository marketReviewRepository;
        @Mock MarketListingRepository marketListingRepository;
        @Mock MarketOrderRepository marketOrderRepository;

        @Test
        @DisplayName("ReviewService blocks non-completed work orders, non-requester reviews, self-reviews, and duplicates")
        void reviewServiceEnforcesVerifiedCompletionAndOwnership() {
            ReviewService service = new ReviewService(
                    serviceReviewRepository, workOrderRepository, providerRepository, userRepository, new ReviewEngine());

            AppUser resident = user(10L, "Resident", 1L);
            AppUser outsider = user(11L, "Outsider", 1L);
            AppUser providerUser = user(20L, "Provider", 1L);

            ServiceProvider provider = ServiceProvider.builder()
                    .id(200L).user(providerUser).businessName("FixIt").build();
            ServiceRequest req = ServiceRequest.builder()
                    .id(300L).requester(resident).community(community(1L)).build();

            WorkOrder inProgress = WorkOrder.builder()
                    .id(400L).serviceRequest(req).provider(provider).status(WorkOrderStatus.IN_PROGRESS).build();
            when(workOrderRepository.findById(400L)).thenReturn(Optional.of(inProgress));

            CreateReviewRequest req1 = CreateReviewRequest.builder().workOrderId(400L).reviewerId(10L).rating(5).build();
            assertThatThrownBy(() -> service.createReview(req1))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("COMPLETED");

            WorkOrder completed = WorkOrder.builder()
                    .id(401L).serviceRequest(req).provider(provider).status(WorkOrderStatus.COMPLETED).build();
            when(workOrderRepository.findById(401L)).thenReturn(Optional.of(completed));

            CreateReviewRequest outsiderReq = CreateReviewRequest.builder().workOrderId(401L).reviewerId(outsider.getId()).rating(5).build();
            assertThatThrownBy(() -> service.createReview(outsiderReq))
                    .isInstanceOf(UnauthorizedActionException.class);

            WorkOrder selfWo = WorkOrder.builder()
                    .id(402L)
                    .serviceRequest(ServiceRequest.builder().id(301L).requester(providerUser).build())
                    .provider(provider)
                    .status(WorkOrderStatus.COMPLETED)
                    .build();
            when(workOrderRepository.findById(402L)).thenReturn(Optional.of(selfWo));

            CreateReviewRequest selfReq = CreateReviewRequest.builder().workOrderId(402L).reviewerId(20L).rating(5).build();
            assertThatThrownBy(() -> service.createReview(selfReq))
                    .isInstanceOf(UnauthorizedActionException.class);

            when(serviceReviewRepository.findByWorkOrderId(401L))
                    .thenReturn(Optional.of(ServiceReview.builder().id(99L).build()));
            CreateReviewRequest dupReq = CreateReviewRequest.builder().workOrderId(401L).reviewerId(10L).rating(5).build();
            assertThatThrownBy(() -> service.createReview(dupReq))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("already been reviewed");

            // Valid completed review succeeds
            when(serviceReviewRepository.findByWorkOrderId(401L)).thenReturn(Optional.empty());
            when(userRepository.findById(10L)).thenReturn(Optional.of(resident));
            when(serviceReviewRepository.save(any(ServiceReview.class))).thenAnswer(inv -> {
                ServiceReview r = inv.getArgument(0);
                r.setId(500L);
                r.setCreatedAt(LocalDateTime.now());
                return r;
            });
            when(serviceReviewRepository.calculateAverageRating(200L)).thenReturn(5.0);

            ReviewResponse response = service.createReview(dupReq);
            assertThat(response.getId()).isEqualTo(500L);
            assertThat(response.getRating()).isEqualTo(5);
        }

        @Test
        @DisplayName("HsRatingService rejects uncompleted bookings and wrong customer, allows COMPLETED rating")
        void hsRatingServiceRequiresCompletedCustomerBooking() {
            HsRatingService service = new HsRatingService(hsRatingRepository, hsWorkerService);
            ReflectionTestUtils.setField(service, "bookingRepo", hsBookingRepository);
            ReflectionTestUtils.setField(service, "workerRepo", hsWorkerRepository);

            HsBooking assigned = HsBooking.builder().id(1L).userId(10L).workerId(50L).status("ASSIGNED").build();
            when(hsBookingRepository.findById(1L)).thenReturn(Optional.of(assigned));

            HsBookingRating rating = HsBookingRating.builder().bookingId(1L).userId(10L).workerId(50L).overall(5).build();
            assertThatThrownBy(() -> service.rate(rating))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("completed");

            HsBooking completed = HsBooking.builder().id(2L).userId(10L).workerId(50L).status("COMPLETED").build();
            when(hsBookingRepository.findById(2L)).thenReturn(Optional.of(completed));
            HsBookingRating otherUserRating = HsBookingRating.builder().bookingId(2L).userId(99L).workerId(50L).overall(5).build();
            assertThatThrownBy(() -> service.rate(otherUserRating))
                    .isInstanceOf(IllegalStateException.class);

            when(hsWorkerRepository.findById(50L)).thenReturn(Optional.of(HsWorker.builder().id(50L).userId(77L).build()));
            when(hsRatingRepository.findByBookingId(2L)).thenReturn(Optional.empty());
            when(hsRatingRepository.save(any(HsBookingRating.class))).thenAnswer(inv -> {
                HsBookingRating r = inv.getArgument(0);
                r.setId(88L);
                return r;
            });

            HsBookingRating valid = HsBookingRating.builder().bookingId(2L).userId(10L).workerId(999L).overall(5).build();
            HsBookingRating saved = service.rate(valid);
            assertThat(saved.getWorkerId()).isEqualTo(50L);
            verify(hsWorkerService).refreshWorkerRating(50L);
        }

        private RatingRequest ratingRequest(long vendorId, Long bookingId, double score, String comment) {
            RatingRequest req = new RatingRequest();
            req.setVendorId(vendorId);
            req.setBookingId(bookingId);
            req.setOverallRating(BigDecimal.valueOf(score));
            req.setComment(comment);
            return req;
        }

        @Test
        @DisplayName("VmsRatingService blocks missing/uncompleted booking and self-rating")
        void vmsRatingServiceEnforcesBookingVerification() {
            VmsRatingService service = new VmsRatingService(vmsRatingRepository, vmsVendorRepository, vmsPerformanceRepository);
            ReflectionTestUtils.setField(service, "bookingRepo", vmsBookingRepository);

            Community comm = community(1L);
            AppUser vendorUser = user(20L, "VendorUser", 1L);
            AppUser resident = user(10L, "Resident", 1L);
            VmsVendor vendor = VmsVendor.builder().id(5L).user(vendorUser).businessName("Sparkle").build();

            when(vmsVendorRepository.findById(5L)).thenReturn(Optional.of(vendor));

            RatingRequest noBooking = ratingRequest(5L, null, 5.0, null);
            assertThatThrownBy(() -> service.submitRating(noBooking, resident, comm))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("bookingId");

            RatingRequest selfReq = ratingRequest(5L, 70L, 5.0, null);
            assertThatThrownBy(() -> service.submitRating(selfReq, vendorUser, comm))
                    .isInstanceOf(UnauthorizedActionException.class);

            VmsBooking completedBooking = VmsBooking.builder()
                    .id(70L).vendor(vendor).resident(resident).community(comm).status(VmsBooking.BookingStatus.COMPLETED).build();
            when(vmsBookingRepository.findById(70L)).thenReturn(Optional.of(completedBooking));
            when(vmsRatingRepository.findByVendorIdAndUserIdAndBookingId(5L, 10L, 70L)).thenReturn(Optional.empty());
            when(vmsRatingRepository.save(any(VmsRating.class))).thenAnswer(inv -> {
                VmsRating r = inv.getArgument(0);
                r.setId(90L);
                return r;
            });

            RatingRequest validReq = ratingRequest(5L, 70L, 4.5, "Great");
            RatingResponse resp = service.submitRating(validReq, resident, comm);
            assertThat(resp.getId()).isEqualTo(90L);
        }

        @Test
        @DisplayName("MarketReviewService blocks non-buyers and duplicate reviews, allows verified delivered buyers")
        void marketReviewServiceRequiresCompletedPurchaseAndNoDuplicate() {
            MarketReviewService service = new MarketReviewService(marketReviewRepository, marketListingRepository);
            ReflectionTestUtils.setField(service, "orderRepository", marketOrderRepository);

            AppUser seller = user(1L, "Seller", 10L);
            AppUser buyer = user(2L, "Buyer", 10L);
            MarketListing listing = MarketListing.builder().id(30L).seller(seller).title("Chair").build();

            when(marketListingRepository.findById(30L)).thenReturn(Optional.of(listing));
            when(marketReviewRepository.existsByListingIdAndReviewerId(30L, 2L)).thenReturn(false);
            when(marketOrderRepository.existsCompletedPurchaseForListing(2L, 30L)).thenReturn(false);

            MarketReviewRequest.Create req = MarketReviewRequest.Create.builder()
                    .listingId(30L).rating(5).comment("Nice").build();

            assertThatThrownBy(() -> service.addReview(req, buyer))
                    .isInstanceOf(UnauthorizedActionException.class);

            when(marketOrderRepository.existsCompletedPurchaseForListing(2L, 30L)).thenReturn(true);
            when(marketReviewRepository.save(any(MarketReview.class))).thenAnswer(inv -> {
                MarketReview r = inv.getArgument(0);
                r.setId(55L);
                r.setCreatedAt(LocalDateTime.now());
                return r;
            });

            MarketReviewResponse resp = service.addReview(req, buyer);
            assertThat(resp.getId()).isEqualTo(55L);
            assertThat(resp.getRating()).isEqualTo(5);

            when(marketReviewRepository.existsByListingIdAndReviewerId(30L, 2L)).thenReturn(true);
            assertThatThrownBy(() -> service.addReview(req, buyer))
                    .isInstanceOf(IllegalStateException.class);
        }
    }

    @Nested
    @DisplayName("2. Automated Technician & Provider Dispatch")
    class AutoDispatchTests {

        @Mock HsBookingRepository hsBookingRepo;
        @Mock HsWorkerAvailabilityRepository availRepo;
        @Mock HsWorkerRepository workerRepo;
        @Mock HsWorkerSkillRepository skillRepo;
        @Mock SlotContentionPricingService slotPricingService;

        @Mock ServiceRequestRepository requestRepository;
        @Mock ServiceCategoryRepository categoryRepository;
        @Mock ServiceProviderRepository providerRepository;
        @Mock ProviderServiceOfferingRepository offeringRepository;
        @Mock WorkOrderRepository workOrderRepository;
        @Mock AuditService auditService;
        @Mock SchedulingEngine schedulingEngine;

        @Test
        @DisplayName("HsBookingService auto-allocates highest-ranked skilled worker with travel-buffer clearance")
        void hsBookingAutoAllocateRespectsSkillRankAndTravelBuffer() {
            HsBookingService service = new HsBookingService(hsBookingRepo, availRepo);
            ReflectionTestUtils.setField(service, "workerRepo", workerRepo);
            ReflectionTestUtils.setField(service, "skillRepo", skillRepo);
            ReflectionTestUtils.setField(service, "slotPricingService", slotPricingService);

            LocalDate date = LocalDate.of(2026, 12, 10);
            HsWorker topWorkerBusyInOtherCommunity = HsWorker.builder()
                    .id(1L).communityId(100L).name("Arjun").rating(BigDecimal.valueOf(4.9)).totalJobs(80).isActive(true).build();
            HsWorker nextBestWorker = HsWorker.builder()
                    .id(2L).communityId(100L).name("Vikram").rating(BigDecimal.valueOf(4.6)).totalJobs(40).isActive(true).build();

            when(workerRepo.findByCommunityIdAndIsActiveTrue(100L))
                    .thenReturn(List.of(nextBestWorker, topWorkerBusyInOtherCommunity));
            when(skillRepo.findByCategory("PLUMBING")).thenReturn(List.of(
                    HsWorkerSkill.builder().workerId(1L).category("PLUMBING").isPrimary(true).build(),
                    HsWorkerSkill.builder().workerId(2L).category("PLUMBING").isPrimary(true).build()));

            HsWorkerAvailability slot1 = HsWorkerAvailability.builder()
                    .id(11L).workerId(1L).communityId(100L).availableDate(date)
                    .slotStart(LocalTime.of(10, 0)).slotEnd(LocalTime.of(11, 0)).isBooked(false).build();
            HsWorkerAvailability slot2 = HsWorkerAvailability.builder()
                    .id(12L).workerId(2L).communityId(100L).availableDate(date)
                    .slotStart(LocalTime.of(10, 0)).slotEnd(LocalTime.of(11, 0)).isBooked(false).build();
            when(availRepo.findByCommunityIdAndAvailableDateAndIsBookedFalse(100L, date))
                    .thenReturn(List.of(slot1, slot2));

            when(slotPricingService.isSlotClearWithTravelBuffer(1L, 100L, date, LocalTime.of(10, 0), LocalTime.of(11, 0)))
                    .thenReturn(false);
            when(slotPricingService.isSlotClearWithTravelBuffer(2L, 100L, date, LocalTime.of(10, 0), LocalTime.of(11, 0)))
                    .thenReturn(true);
            when(availRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
            when(hsBookingRepo.save(any())).thenAnswer(inv -> {
                HsBooking b = inv.getArgument(0);
                b.setId(500L);
                return b;
            });

            HsBooking booked = service.autoBookAppointment(
                    100L, 10L, "PLUMBING", date, LocalTime.of(9, 0), LocalTime.of(12, 0),
                    "A-402", BigDecimal.valueOf(499));

            assertThat(booked.getWorkerId()).isEqualTo(2L);
            assertThat(booked.getStatus()).isEqualTo("ASSIGNED");
            assertThat(slot2.getIsBooked()).isTrue();
            assertThat(slot1.getIsBooked()).isFalse();
        }

        @Test
        @DisplayName("ServiceRequestService autoAssignProvider ranks verified providers and honors schedule availability")
        void serviceRequestAutoAssignPicksTopAvailableProvider() {
            ServiceRequestService service = new ServiceRequestService(
                    requestRepository, categoryRepository, providerRepository, offeringRepository, workOrderRepository, auditService);
            ReflectionTestUtils.setField(service, "recommendationEngine", new RecommendationEngine());
            ReflectionTestUtils.setField(service, "schedulingEngine", schedulingEngine);

            Community comm = community(100L);
            ServiceDomain domain = ServiceDomain.builder().id(1L).name("Home").build();
            ServiceCategory cat = ServiceCategory.builder().id(5L).name("Electrician").domain(domain).build();
            AppUser requester = user(1L, "Resident", 100L);
            LocalDate prefDate = LocalDate.of(2026, 12, 12);

            ServiceRequest req = ServiceRequest.builder()
                    .id(60L).requester(requester).community(comm).category(cat).title("Fan install")
                    .preferredDate(prefDate).preferredTimeSlot("10:00")
                    .status(ServiceRequestStatus.SUBMITTED).build();

            ServiceProvider p1 = ServiceProvider.builder()
                    .id(101L).community(comm).user(user(21L, "Top Busy", 100L))
                    .businessName("Top Busy").avgRating(BigDecimal.valueOf(4.9)).totalJobsCompleted(30)
                    .verificationStatus(VerificationStatus.VERIFIED).build();
            ServiceProvider p2 = ServiceProvider.builder()
                    .id(102L).community(comm).user(user(22L, "Available Pro", 100L))
                    .businessName("Available Pro").avgRating(BigDecimal.valueOf(4.5)).totalJobsCompleted(15)
                    .verificationStatus(VerificationStatus.VERIFIED).build();

            ProviderServiceOffering o1 = ProviderServiceOffering.builder()
                    .id(201L).provider(p1).category(cat).basePrice(BigDecimal.valueOf(350)).pricingUnit(PricingUnit.FLAT).available(true).build();
            ProviderServiceOffering o2 = ProviderServiceOffering.builder()
                    .id(202L).provider(p2).category(cat).basePrice(BigDecimal.valueOf(400)).pricingUnit(PricingUnit.FLAT).available(true).build();

            when(requestRepository.findById(60L)).thenReturn(Optional.of(req));
            when(offeringRepository.findVerifiedByCategoryAndCommunity(eq(5L), eq(100L), any(Pageable.class)))
                    .thenReturn(new PageImpl<>(List.of(o1, o2)));
            when(schedulingEngine.getAvailableSlots(101L, prefDate))
                    .thenReturn(List.of(AvailableSlotDto.builder()
                            .date(prefDate).startTime(LocalTime.of(10, 0)).endTime(LocalTime.of(11, 0)).isAvailable(false).build()));
            when(schedulingEngine.getAvailableSlots(102L, prefDate))
                    .thenReturn(List.of(AvailableSlotDto.builder()
                            .date(prefDate).startTime(LocalTime.of(10, 0)).endTime(LocalTime.of(11, 0)).isAvailable(true).build()));
            when(offeringRepository.findById(202L)).thenReturn(Optional.of(o2));
            when(requestRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
            when(workOrderRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

            ServiceRequestResponse resp = service.autoAssignProvider(60L);

            assertThat(resp.getStatus()).isEqualTo("ASSIGNED");
            assertThat(resp.getAssignedProviderId()).isEqualTo(102L);
            assertThat(resp.getAssignedOfferingId()).isEqualTo(202L);
            assertThat(resp.getEstimatedCost()).isEqualByComparingTo("400");
        }
    }

    @Nested
    @DisplayName("3. Multi-Community Provider Pricing & Profiles")
    class MultiCommunityProviderTests {

        @Mock ServiceProviderRepository providerRepository;
        @Mock ProviderServiceOfferingRepository offeringRepository;
        @Mock ServiceCategoryRepository categoryRepository;
        @Mock AuditService auditService;
        @Mock PiiMaskingService piiMaskingService;

        @Test
        @DisplayName("Same user registers separate provider profiles and distinct community offerings/pricing")
        void multiCommunityRegistrationAndPerCommunityPricing() {
            ServiceProviderService service = new ServiceProviderService(
                    providerRepository, offeringRepository, categoryRepository, auditService, piiMaskingService);

            AppUser user = user(1L, "Multi Provider", 100L);
            Community commA = community(100L);
            Community commB = community(200L);

            ServiceProvider profileA = ServiceProvider.builder()
                    .id(10L).user(user).community(commA).businessName("Services Comm A")
                    .verificationStatus(VerificationStatus.VERIFIED)
                    .createdAt(LocalDateTime.now()).updatedAt(LocalDateTime.now()).build();
            ServiceProvider profileB = ServiceProvider.builder()
                    .id(20L).user(user).community(commB).businessName("Services Comm B")
                    .verificationStatus(VerificationStatus.VERIFIED)
                    .createdAt(LocalDateTime.now()).updatedAt(LocalDateTime.now()).build();

            ServiceDomain domain = ServiceDomain.builder().id(1L).name("Home").build();
            ServiceCategory cat = ServiceCategory.builder().id(5L).name("Plumber").domain(domain).build();

            when(providerRepository.findByUserIdAndCommunityId(1L, 100L)).thenReturn(Optional.of(profileA));
            when(providerRepository.findByUserIdAndCommunityId(1L, 200L)).thenReturn(Optional.of(profileB));
            when(categoryRepository.findById(5L)).thenReturn(Optional.of(cat));
            when(offeringRepository.save(any(ProviderServiceOffering.class))).thenAnswer(inv -> {
                ProviderServiceOffering o = inv.getArgument(0);
                o.setId(o.getProvider().getId() == 10L ? 1001L : 1002L);
                o.setCreatedAt(LocalDateTime.now());
                o.setUpdatedAt(LocalDateTime.now());
                return o;
            });

            CreateOfferingRequest reqA = new CreateOfferingRequest();
            reqA.setCommunityId(100L);
            reqA.setCategoryId(5L);
            reqA.setTitle("Pipe Fix");
            reqA.setBasePrice(BigDecimal.valueOf(300));
            reqA.setPricingUnit("FLAT");

            CreateOfferingRequest reqB = new CreateOfferingRequest();
            reqB.setCommunityId(200L);
            reqB.setCategoryId(5L);
            reqB.setTitle("Pipe Fix");
            reqB.setBasePrice(BigDecimal.valueOf(450));
            reqB.setPricingUnit("FLAT");

            ServiceOfferingResponse respA = service.createOffering(1L, reqA);
            ServiceOfferingResponse respB = service.createOffering(1L, reqB);

            assertThat(respA.getProviderId()).isEqualTo(10L);
            assertThat(respA.getBasePrice()).isEqualByComparingTo("300");
            assertThat(respB.getProviderId()).isEqualTo(20L);
            assertThat(respB.getBasePrice()).isEqualByComparingTo("450");

            when(providerRepository.findAllByUserId(1L)).thenReturn(List.of(profileA, profileB));
            List<ServiceProviderResponse> profiles = service.listMyProfiles(1L);
            assertThat(profiles).hasSize(2);
            assertThat(profiles).extracting(ServiceProviderResponse::getCommunityId).containsExactlyInAnyOrder(100L, 200L);

            RegisterProviderRequest dupInB = new RegisterProviderRequest();
            dupInB.setProviderType("INDIVIDUAL");
            dupInB.setCommunityId(200L);
            assertThatThrownBy(() -> service.register(dupInB, user))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("this community");
        }
    }
}
