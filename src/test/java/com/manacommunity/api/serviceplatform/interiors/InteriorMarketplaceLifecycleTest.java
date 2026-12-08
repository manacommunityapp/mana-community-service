package com.manacommunity.api.serviceplatform.interiors;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.commerce.core.repository.CommerceProductRepository;
import com.manacommunity.api.commerce.core.service.CommerceCoreService;
import com.manacommunity.api.constants.PermissionConstants;
import com.manacommunity.api.constants.permissions.ServicePlatformPermissions;
import com.manacommunity.api.media.repository.MediaRepository;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.payments.dto.CashfreeCreateOrderRequest;
import com.manacommunity.api.payments.dto.CashfreeOrderResponse;
import com.manacommunity.api.payments.entity.CashfreeOrder;
import com.manacommunity.api.payments.repository.CashfreeOrderRepository;
import com.manacommunity.api.payments.repository.RazorpayOrderRepository;
import com.manacommunity.api.payments.service.CashfreePaymentService;
import com.manacommunity.api.payments.service.PaymentAmountResolver;
import com.manacommunity.api.payments.service.RazorpayPaymentService;
import com.manacommunity.api.payments.sqs.PaymentEventsSqsHandler;
import com.manacommunity.api.security.AuditService;
import com.manacommunity.api.serviceplatform.dto.request.AssignProviderRequest;
import com.manacommunity.api.serviceplatform.dto.request.CreateServiceRequestDto;
import com.manacommunity.api.serviceplatform.dto.request.UpdateWorkOrderStatusRequest;
import com.manacommunity.api.serviceplatform.dto.response.ServiceOfferingResponse;
import com.manacommunity.api.serviceplatform.dto.response.ServiceProviderResponse;
import com.manacommunity.api.serviceplatform.dto.response.ServiceRequestResponse;
import com.manacommunity.api.serviceplatform.dto.response.WorkOrderResponse;
import com.manacommunity.api.serviceplatform.entity.ServiceCategory;
import com.manacommunity.api.serviceplatform.entity.ServiceProvider;
import com.manacommunity.api.serviceplatform.entity.ServiceRequest;
import com.manacommunity.api.serviceplatform.entity.WorkOrder;
import com.manacommunity.api.serviceplatform.entity.enums.ServiceRequestStatus;
import com.manacommunity.api.serviceplatform.entity.enums.VerificationStatus;
import com.manacommunity.api.serviceplatform.entity.enums.WorkOrderStatus;
import com.manacommunity.api.serviceplatform.interiors.dto.InteriorProjectDtos.*;
import com.manacommunity.api.serviceplatform.interiors.entity.*;
import com.manacommunity.api.serviceplatform.interiors.repository.*;
import com.manacommunity.api.serviceplatform.interiors.service.InteriorMarketplaceService;
import com.manacommunity.api.serviceplatform.interiors.service.InteriorPaymentCallbackService;
import com.manacommunity.api.serviceplatform.pricing.entity.ServiceQuote;
import com.manacommunity.api.serviceplatform.pricing.repository.ServiceQuoteRepository;
import com.manacommunity.api.serviceplatform.repository.*;
import com.manacommunity.api.serviceplatform.review.dto.CreateReviewRequest;
import com.manacommunity.api.serviceplatform.review.dto.ReviewResponse;
import com.manacommunity.api.serviceplatform.review.repository.ServiceReviewRepository;
import com.manacommunity.api.serviceplatform.review.service.ReviewService;
import com.manacommunity.api.serviceplatform.service.ServiceProviderService;
import com.manacommunity.api.serviceplatform.service.ServiceRequestService;
import com.manacommunity.api.serviceplatform.service.WorkOrderService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.platform.sqs.SqsEventEnvelope;
import com.manacommunity.platform.sqs.SqsProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * End-to-end transaction validation for the Interiors Marketplace lifecycle:
 * Customer brief -> designer discovery -> site visit -> quotation -> revisions ->
 * approval -> milestone payments -> project progress -> completion -> reviews.
 */
@ExtendWith(MockitoExtension.class)
class InteriorMarketplaceLifecycleTest {

    @Mock private ServiceCategoryRepository categoryRepository;
    @Mock private ServiceProviderRepository providerRepository;
    @Mock private ProviderServiceOfferingRepository offeringRepository;
    @Mock private ServiceRequestRepository requestRepository;
    @Mock private WorkOrderRepository workOrderRepository;
    @Mock private ServiceQuoteRepository quoteRepository;
    @Mock private InteriorQuoteLineItemRepository quoteLineItemRepository;
    @Mock private ServiceReviewRepository reviewRepository;
    @Mock private InteriorProjectInvitationRepository invitationRepository;
    @Mock private InteriorSavedDesignerRepository savedDesignerRepository;
    @Mock private InteriorSavedInspirationRepository inspirationRepository;
    @Mock private InteriorChangeRequestRepository changeRequestRepository;
    @Mock private InteriorPaymentMilestoneRepository paymentMilestoneRepository;
    @Mock private InteriorPaymentEventRepository paymentEventRepository;
    @Mock private ServiceProviderCredentialRepository credentialRepository;
    @Mock private ServiceProviderCredentialAuditRepository credentialAuditRepository;
    @Mock private InteriorSiteVisitRepository siteVisitRepository;
    @Mock private CommerceProductRepository productRepository;
    @Mock private RazorpayOrderRepository razorpayOrderRepository;
    @Mock private ObjectProvider<RazorpayPaymentService> razorpayPaymentServiceProvider;
    @Mock private CashfreeOrderRepository cashfreeOrderRepository;
    @Mock private ObjectProvider<CashfreePaymentService> cashfreePaymentServiceProvider;
    @Mock private CashfreePaymentService cashfreePaymentService;
    @Mock private MediaRepository mediaRepository;
    @Mock private CommerceCoreService commerceCoreService;
    @Mock private ServiceProviderService providerService;
    @Mock private ServiceRequestService requestService;
    @Mock private ReviewService reviewService;
    @Mock private AuditService auditService;

    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
    private InteriorMarketplaceService service;
    private WorkOrderService workOrderService;

    private Community community;
    private AppUser customer;
    private AppUser designerUser;
    private ServiceCategory interiorCategory;
    private ServiceProvider designer;

    @BeforeEach
    void setUp() {
        service = new InteriorMarketplaceService(
                objectMapper,
                categoryRepository,
                providerRepository,
                offeringRepository,
                requestRepository,
                workOrderRepository,
                quoteRepository,
                quoteLineItemRepository,
                reviewRepository,
                invitationRepository,
                savedDesignerRepository,
                inspirationRepository,
                changeRequestRepository,
                paymentMilestoneRepository,
                paymentEventRepository,
                credentialRepository,
                credentialAuditRepository,
                siteVisitRepository,
                productRepository,
                razorpayOrderRepository,
                razorpayPaymentServiceProvider,
                cashfreeOrderRepository,
                cashfreePaymentServiceProvider,
                mediaRepository,
                commerceCoreService,
                providerService,
                requestService,
                reviewService
        );
        workOrderService = new WorkOrderService(workOrderRepository, providerRepository, requestRepository, auditService);

        community = new Community();
        community.setId(1L);
        community.setName("Mana Greens");

        customer = AppUser.builder().id(10L).email("resident@mana.test").fullName("Asha Resident").community(community).build();
        designerUser = AppUser.builder().id(20L).email("designer@mana.test").fullName("Vikram Studio").community(community).build();

        interiorCategory = ServiceCategory.builder().id(16L).name("Interior Works").slug("interior-works").active(true).build();
        designer = ServiceProvider.builder()
                .id(100L)
                .user(designerUser)
                .community(community)
                .businessName("Vikram Design Studio")
                .verificationStatus(VerificationStatus.VERIFIED)
                .totalJobsCompleted(2)
                .build();
    }

    @Test
    @DisplayName("RBAC grants Create Service Request to resident/member roles")
    void residentsHaveCreateServiceRequestAuthority() {
        assertThat(PermissionConstants.MEMBER_PERMISSIONS).contains(ServicePlatformPermissions.CREATE_SERVICE_REQUEST);
        assertThat(PermissionConstants.USER_PERMISSIONS).contains(ServicePlatformPermissions.CREATE_SERVICE_REQUEST);
        assertThat(PermissionConstants.getPermissionsForRole("RESIDENT")).contains(ServicePlatformPermissions.CREATE_SERVICE_REQUEST);
        assertThat(PermissionConstants.getPermissionsForRole("OWNER")).contains(ServicePlatformPermissions.CREATE_SERVICE_REQUEST);
        assertThat(PermissionConstants.getPermissionsForRole("TENANT")).contains(ServicePlatformPermissions.CREATE_SERVICE_REQUEST);
    }

    @Test
    @DisplayName("Complete 10-step interiors transaction succeeds end-to-end")
    void fullTenStepLifecycle() {
        // Step 1 & 2: Designer discovery + Customer project brief
        ServiceProviderResponse designerDto = ServiceProviderResponse.builder()
                .id(100L).userId(20L).userName("Vikram Studio").providerType("COMPANY")
                .businessName("Vikram Design Studio").verificationStatus("VERIFIED")
                .serviceAreas("[\"Miyapur\"]").totalJobsCompleted(2)
                .offerings(List.of(ServiceOfferingResponse.builder()
                        .id(500L).categoryName("Interior Works").title("Full Home Interiors")
                        .basePrice(new BigDecimal("150000")).pricingUnit("PROJECT").build()))
                .build();

        when(categoryRepository.findBySlugAndActiveTrue("interior-works")).thenReturn(Optional.of(interiorCategory));
        when(categoryRepository.findBySlugAndActiveTrue("renovation")).thenReturn(Optional.empty());
        when(providerRepository.findVerifiedInteriorProviders(eq(1L), any())).thenReturn(List.of(designer));
        when(providerService.getProviderForCommunity(100L, 1L)).thenReturn(designerDto);
        when(providerRepository.findById(100L)).thenReturn(Optional.of(designer));

        List<DesignerProfile> discovered = service.listDesigners(1L, "Miyapur", null);
        assertThat(discovered).hasSize(1);
        assertThat(discovered.get(0).offerings()).hasSize(1);

        ServiceRequest project = ServiceRequest.builder()
                .id(200L).requester(customer).community(community).category(interiorCategory)
                .title("3 BHK Apartment interiors · Miyapur").status(ServiceRequestStatus.SUBMITTED).build();

        when(requestService.createRequest(any(CreateServiceRequestDto.class), eq(customer)))
                .thenAnswer(inv -> {
                    CreateServiceRequestDto dto = inv.getArgument(0);
                    project.setCustomFieldValues(dto.getCustomFieldValues());
                    project.setDescription(dto.getDescription());
                    return ServiceRequestResponse.builder().id(200L).status("SUBMITTED").build();
                });
        when(requestRepository.findById(200L)).thenReturn(Optional.of(project));
        when(requestRepository.save(any(ServiceRequest.class))).thenAnswer(inv -> inv.getArgument(0));

        InteriorProjectInvitation invitation = InteriorProjectInvitation.builder()
                .id(300L).serviceRequest(project).provider(designer).status("INVITED").build();
        when(invitationRepository.save(any())).thenReturn(invitation);
        when(invitationRepository.findByServiceRequestId(200L)).thenReturn(List.of(invitation));
        when(invitationRepository.findByServiceRequestIdAndProviderId(200L, 100L)).thenReturn(Optional.of(invitation));

        ProjectResponse createdProject = service.createProject(new BriefRequest(
                "Apartment", "3 BHK", "Miyapur", "Modern", List.of("Kitchen", "Living room"),
                new BigDecimal("500000"), new BigDecimal("1000000"), "Full modular kitchen and wardrobes",
                LocalDate.now().plusDays(7), List.of(100L)), customer);
        assertThat(createdProject.id()).isEqualTo(200L);
        assertThat(createdProject.invitedDesignerIds()).containsExactly(100L);

        // Step 3: Site visit request -> confirm -> complete with measurements
        List<InteriorSiteVisit> savedVisits = new ArrayList<>();
        when(siteVisitRepository.save(any(InteriorSiteVisit.class))).thenAnswer(inv -> {
            InteriorSiteVisit v = inv.getArgument(0);
            if (v.getId() == null) v.setId(400L);
            savedVisits.clear();
            savedVisits.add(v);
            return v;
        });
        when(siteVisitRepository.lockByIdAndServiceRequestId(400L, 200L)).thenAnswer(inv -> Optional.of(savedVisits.get(0)));
        when(siteVisitRepository.findByServiceRequestIdOrderByScheduledDateAscIdAsc(200L)).thenAnswer(inv -> savedVisits);

        SiteVisitResponse visitRequested = service.requestSiteVisit(
                200L, 10L, 1L, new SiteVisitRequest(100L, LocalDate.now().plusDays(2), "10:00 AM - 12:00 PM", "Tower B, Flat 502"));
        assertThat(visitRequested.status()).isEqualTo("REQUESTED");

        SiteVisitResponse visitConfirmed = service.updateSiteVisit(
                200L, 400L, 20L, 1L, new SiteVisitUpdate("CONFIRMED", null, null, null, null));
        assertThat(visitConfirmed.status()).isEqualTo("CONFIRMED");

        SiteVisitResponse visitCompleted = service.updateSiteVisit(
                200L, 400L, 20L, 1L, new SiteVisitUpdate("COMPLETED", null, null, "Laser measured", "Kitchen 12x10ft"));
        assertThat(visitCompleted.status()).isEqualTo("COMPLETED");
        assertThat(visitCompleted.measurementsSummary()).isEqualTo("Kitchen 12x10ft");

        // Step 4 & 5: Quotation -> Revision Request -> Revised Quotation v2
        when(providerRepository.findByUserIdAndCommunityId(20L, 1L)).thenReturn(Optional.of(designer));
        List<ServiceQuote> quotesStore = new ArrayList<>();
        when(quoteRepository.findByServiceRequestIdAndProviderId(200L, 100L)).thenAnswer(inv -> quotesStore.stream().findFirst());
        when(quoteRepository.save(any(ServiceQuote.class))).thenAnswer(inv -> {
            ServiceQuote q = inv.getArgument(0);
            if (q.getId() == null) q.setId(600L);
            if (q.getCreatedAt() == null) q.setCreatedAt(LocalDateTime.now());
            quotesStore.clear();
            quotesStore.add(q);
            return q;
        });
        when(quoteRepository.findById(600L)).thenAnswer(inv -> Optional.of(quotesStore.get(0)));
        when(quoteRepository.findByServiceRequestIdOrderByCreatedAtDesc(200L)).thenAnswer(inv -> quotesStore);
        when(quoteLineItemRepository.findByQuoteIdOrderByPositionAsc(600L)).thenReturn(List.of());

        QuoteRequest v1Request = new QuoteRequest(
                new BigDecimal("118000.00"), 30, new BigDecimal("80000"), new BigDecimal("20000"),
                new BigDecimal("18000"), "Initial BOQ",
                List.of(new QuoteLineItemRequest("MATERIAL", "BWP Kitchen", new BigDecimal("1"), "lot",
                        new BigDecimal("100000.00"), BigDecimal.ZERO, new BigDecimal("18"), null, null)));
        QuoteResponse quoteV1 = service.submitQuote(200L, 20L, v1Request);
        assertThat(quoteV1.versionNumber()).isEqualTo(1);
        assertThat(quoteV1.status()).isEqualTo("SUBMITTED");

        QuoteResponse revisionRequested = service.requestQuoteRevision(200L, 600L, 10L, 1L, new QuoteRevisionRequest("Switch to HDHMR and reduce cost"));
        assertThat(revisionRequested.status()).isEqualTo("REVISION_REQUESTED");
        assertThat(revisionRequested.revisionRequested()).isTrue();

        QuoteRequest v2Request = new QuoteRequest(
                new BigDecimal("106200.00"), 28, new BigDecimal("70000"), new BigDecimal("20000"),
                new BigDecimal("16200"), "Revised BOQ with HDHMR",
                List.of(new QuoteLineItemRequest("MATERIAL", "HDHMR Kitchen", new BigDecimal("1"), "lot",
                        new BigDecimal("90000.00"), BigDecimal.ZERO, new BigDecimal("18"), null, null)));
        QuoteResponse quoteV2 = service.submitQuote(200L, 20L, v2Request);
        assertThat(quoteV2.versionNumber()).isEqualTo(2);
        assertThat(quoteV2.revisionRequested()).isFalse();
        assertThat(quoteV2.status()).isEqualTo("SUBMITTED");

        // Step 6: Customer approves quote -> assigns designer & creates WorkOrder
        WorkOrder workOrder = WorkOrder.builder()
                .id(700L).serviceRequest(project).provider(designer).community(community)
                .status(WorkOrderStatus.CREATED).build();
        when(requestService.assignProvider(eq(200L), any(AssignProviderRequest.class))).thenAnswer(inv -> {
            project.setAssignedProvider(designer);
            project.setStatus(ServiceRequestStatus.ASSIGNED);
            return ServiceRequestResponse.builder().id(200L).status("ASSIGNED").build();
        });
        when(workOrderRepository.findByServiceRequestId(200L)).thenReturn(Optional.of(workOrder));

        ProjectResponse awarded = service.acceptQuote(200L, 600L, 10L, 1L);
        assertThat(awarded.status()).isEqualTo("ASSIGNED");
        assertThat(quotesStore.get(0).getStatus()).isEqualTo("ACCEPTED");

        // Post-award Change Request -> approved even when WorkOrder.scheduledEnd was null
        InteriorChangeRequest changeReq = InteriorChangeRequest.builder()
                .id(800L).serviceRequest(project).proposedBy(20L).description("Add false ceiling")
                .scopeDelta("Gypsum false ceiling").priceDelta(new BigDecimal("20000.00"))
                .proposedEndDate(LocalDate.now().plusDays(35)).status("PENDING").build();
        when(changeRequestRepository.save(any())).thenReturn(changeReq);
        when(changeRequestRepository.lockByIdAndServiceRequestId(800L, 200L)).thenReturn(Optional.of(changeReq));
        when(workOrderRepository.save(any(WorkOrder.class))).thenAnswer(inv -> inv.getArgument(0));

        ChangeRequestResponse decidedChange = service.decideChangeRequest(
                200L, 800L, 10L, 1L, new ChangeDecision("APPROVED", "Approved with 5 day extension"));
        assertThat(decidedChange.status()).isEqualTo("APPROVED");
        assertThat(project.getEstimatedCost()).isEqualByComparingTo("126200.00");
        assertThat(workOrder.getScheduledEnd()).isNotNull();

        // Step 7 & 8: Milestone Payments (server-side PaymentAmountResolver + Cashfree checkout + SQS callback + linked work-milestone gate)
        InteriorPaymentMilestone milestone = InteriorPaymentMilestone.builder()
                .id(900L).serviceRequest(project).provider(designer).title("Kitchen completion")
                .amount(new BigDecimal("50000.00")).status("SCHEDULED").workMilestoneId("task-kitchen").build();
        when(paymentMilestoneRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(paymentMilestoneRepository.lockByIdAndServiceRequestId(900L, 200L)).thenReturn(Optional.of(milestone));
        when(paymentMilestoneRepository.lockById(900L)).thenReturn(Optional.of(milestone));
        when(paymentMilestoneRepository.findById(900L)).thenReturn(Optional.of(milestone));
        when(cashfreePaymentServiceProvider.getIfAvailable()).thenReturn(cashfreePaymentService);

        // Verify PaymentAmountResolver prices INTERIORS_MILESTONE from stored milestone amount
        PaymentAmountResolver amountResolver = new PaymentAmountResolver(
                mock(com.manacommunity.api.groupbuying.repository.GroupBuyOrderRepository.class),
                mock(com.manacommunity.api.commerce.core.repository.CommerceOrderRepository.class),
                cashfreeOrderRepository,
                mock(com.manacommunity.api.mobility.repository.MobilityTripRepository.class),
                mock(com.manacommunity.api.mobility.repository.MobilityCarpoolBookingRepository.class));
        ReflectionTestUtils.setField(amountResolver, "interiorPaymentMilestoneRepository", paymentMilestoneRepository);
        PaymentAmountResolver.ResolvedAmount resolved = amountResolver.resolve(
                "INTERIORS_MILESTONE", 900L, 1L, 10L, new BigDecimal("1.00"));
        assertThat(resolved.amount()).isEqualByComparingTo("50000.00");
        assertThat(resolved.serverDerived()).isTrue();

        CashfreeOrderResponse cfOrderResp = CashfreeOrderResponse.builder()
                .manaOrderId("MANA-INT-900").amount(new BigDecimal("50000.00")).currency("INR")
                .paymentSessionId("session_abc").appId("app_123").build();
        when(cashfreePaymentService.createOrder(any(CashfreeCreateOrderRequest.class), eq(customer), eq(community)))
                .thenReturn(cfOrderResp);

        PaymentCheckoutResponse checkout = service.createMilestoneCheckout(200L, 900L, customer, 1L);
        assertThat(checkout.gateway()).isEqualTo("CASHFREE");
        assertThat(milestone.getStatus()).isEqualTo("PAYMENT_PENDING");

        // Webhook SQS handler confirms INTERIORS_MILESTONE idempotently
        InteriorPaymentCallbackService callbackService = new InteriorPaymentCallbackService(
                paymentMilestoneRepository, paymentEventRepository);
        PaymentEventsSqsHandler sqsHandler = new PaymentEventsSqsHandler(
                mock(ObjectProvider.class), mock(com.manacommunity.api.sports.repository.SportsEventRegistrationRepository.class),
                mock(ObjectProvider.class), mock(ObjectProvider.class), mock(org.springframework.context.ApplicationEventPublisher.class),
                new SqsProperties(), objectMapper);
        ReflectionTestUtils.setField(sqsHandler, "interiorPaymentCallbackService", callbackService);

        sqsHandler.deliverBusinessConfirmation(new PaymentEventsSqsHandler.CashfreeBusinessConfirmationPayload(
                "MANA-INT-900", "CF-PAY-1", "UPI", new BigDecimal("50000.00"), 10L, "INTERIORS_MILESTONE", 900L));
        assertThat(milestone.getStatus()).isEqualTo("AUTHORIZED");

        // Explicit authorizeMilestone call stays idempotent
        CashfreeOrder cfOrder = CashfreeOrder.builder()
                .manaOrderId("MANA-INT-900").user(customer).referenceType("INTERIORS_MILESTONE")
                .referenceId(900L).amount(new BigDecimal("50000.00")).status("PAID").build();
        PaymentMilestoneResponse authResp = service.authorizeMilestone(
                200L, 900L, "CASHFREE", "MANA-INT-900", null, null, 10L, 1L);
        assertThat(authResp.status()).isEqualTo("AUTHORIZED");

        // Linked work-milestone gate blocks release until checklist item is done + resident approved
        assertThatThrownBy(() -> service.releaseMilestone(200L, 900L, 10L, 1L, null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Approve the linked project milestone");

        workOrder.setChecklistItems("[{\"id\":\"task-kitchen\",\"title\":\"Kitchen installation\",\"done\":true}]");
        service.approveMilestone(200L, "task-kitchen", 10L, 1L);

        PaymentMilestoneResponse released = service.releaseMilestone(200L, 900L, 10L, 1L, null);
        assertThat(released.status()).isEqualTo("RELEASED");
        assertThat(released.payoutReference()).startsWith("INT-ESCROW-200-900-");

        // Step 8 & 9: Work order progress -> IN_PROGRESS -> COMPLETED (increments totalJobsCompleted) -> Resident signoff
        when(workOrderRepository.findById(700L)).thenReturn(Optional.of(workOrder));
        workOrderService.updateStatus(700L, 20L, statusReq("SCHEDULED"));
        workOrderService.updateStatus(700L, 20L, statusReq("EN_ROUTE"));
        workOrderService.updateStatus(700L, 20L, statusReq("ARRIVED"));
        WorkOrderResponse inProgressWo = workOrderService.updateStatus(700L, 20L, statusReq("IN_PROGRESS"));
        assertThat(inProgressWo.getStatus()).isEqualTo("IN_PROGRESS");
        assertThat(project.getStatus()).isEqualTo(ServiceRequestStatus.IN_PROGRESS);

        WorkOrderResponse completedWo = workOrderService.updateStatus(700L, 20L, statusReq("COMPLETED"));
        assertThat(completedWo.getStatus()).isEqualTo("COMPLETED");
        assertThat(completedWo.isProviderSignoff()).isTrue();
        assertThat(designer.getTotalJobsCompleted()).isEqualTo(3);

        WorkOrderResponse signedOff = workOrderService.signoffResident(700L, 10L);
        assertThat(signedOff.isResidentSignoff()).isTrue();

        // Step 10: Customer submits project review
        when(reviewRepository.findByWorkOrderId(700L)).thenReturn(Optional.empty());
        when(reviewService.createReview(any(CreateReviewRequest.class))).thenReturn(
                ReviewResponse.builder().id(1000L).workOrderId(700L).providerId(100L)
                        .providerName("Vikram Design Studio").reviewerId(10L).reviewerName("Asha Resident")
                        .rating(5).qualityRating(5).punctualityRating(5).behaviorRating(5)
                        .comment("Delivered on schedule").verifiedResident(true).createdAt(LocalDateTime.now()).build());

        com.manacommunity.api.serviceplatform.interiors.dto.InteriorProjectDtos.ReviewResponse review = service.submitProjectReview(
                200L, 10L, 1L, new ReviewRequest(5, 5, 5, 5, "Delivered on schedule"));
        assertThat(review.rating()).isEqualTo(5);
        assertThat(review.verifiedResident()).isTrue();
    }

    private static UpdateWorkOrderStatusRequest statusReq(String status) {
        UpdateWorkOrderStatusRequest req = new UpdateWorkOrderStatusRequest();
        req.setStatus(status);
        return req;
    }
}
