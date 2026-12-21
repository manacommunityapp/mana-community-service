package com.manacommunity.api.serviceplatform.service;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.exception.UnauthorizedActionException;
import com.manacommunity.api.security.AuditAction;
import com.manacommunity.api.security.AuditModule;
import com.manacommunity.api.security.AuditService;
import com.manacommunity.api.serviceplatform.dto.request.AssignProviderRequest;
import com.manacommunity.api.serviceplatform.dto.request.CreateServiceRequestDto;
import com.manacommunity.api.serviceplatform.dto.response.ServiceRequestResponse;
import com.manacommunity.api.serviceplatform.dto.response.WorkOrderResponse;
import com.manacommunity.api.serviceplatform.entity.*;
import com.manacommunity.api.serviceplatform.entity.enums.ServiceRequestStatus;
import com.manacommunity.api.serviceplatform.entity.enums.ServiceUrgency;
import com.manacommunity.api.serviceplatform.entity.enums.WorkOrderStatus;
import com.manacommunity.api.serviceplatform.entity.enums.VerificationStatus;
import com.manacommunity.api.serviceplatform.recommendation.dto.ProviderMatchScoreDto;
import com.manacommunity.api.serviceplatform.recommendation.engine.RecommendationEngine;
import com.manacommunity.api.serviceplatform.repository.*;
import com.manacommunity.api.serviceplatform.scheduling.dto.AvailableSlotDto;
import com.manacommunity.api.serviceplatform.scheduling.engine.SchedulingEngine;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class ServiceRequestService {

    private final ServiceRequestRepository requestRepository;
    private final ServiceCategoryRepository categoryRepository;
    private final ServiceProviderRepository providerRepository;
    private final ProviderServiceOfferingRepository offeringRepository;
    private final WorkOrderRepository workOrderRepository;
    private final AuditService auditService;

    @Autowired(required = false)
    private RecommendationEngine recommendationEngine;

    @Autowired(required = false)
    private SchedulingEngine schedulingEngine;

    private static final Set<ServiceRequestStatus> CANCELLABLE = Set.of(
            ServiceRequestStatus.DRAFT, ServiceRequestStatus.SUBMITTED,
            ServiceRequestStatus.MATCHING, ServiceRequestStatus.ASSIGNED);

    @Transactional
    public ServiceRequestResponse createRequest(CreateServiceRequestDto req, AppUser user) {
        ServiceCategory category = categoryRepository.findById(req.getCategoryId())
                .orElseThrow(() -> new ResourceNotFoundException("ServiceCategory", req.getCategoryId()));

        ServiceRequest request = ServiceRequest.builder()
                .requester(user)
                .community(user.getCommunity())
                .category(category)
                .title(req.getTitle())
                .description(req.getDescription())
                .preferredDate(req.getPreferredDate())
                .preferredTimeSlot(req.getPreferredTimeSlot())
                .address(req.getAddress())
                .urgency(req.getUrgency() != null
                        ? parseEnum(ServiceUrgency.class, req.getUrgency())
                        : ServiceUrgency.NORMAL)
                .estimatedCost(req.getEstimatedCost())
                .customFieldValues(req.getCustomFieldValues())
                .attachments(req.getAttachments())
                .status(req.isSubmitImmediately() ? ServiceRequestStatus.SUBMITTED : ServiceRequestStatus.DRAFT)
                .build();

        request = requestRepository.save(request);
        auditService.record(AuditAction.SERVICE_REQUEST_CREATED, AuditModule.SERVICE_PLATFORM,
                "ServiceRequest", String.valueOf(request.getId()));
        return toResponse(request);
    }

    @Transactional
    public ServiceRequestResponse submitRequest(Long requestId, Long userId) {
        ServiceRequest request = requestRepository.findById(requestId)
                .orElseThrow(() -> new ResourceNotFoundException("ServiceRequest", requestId));

        if (!request.getRequester().getId().equals(userId)) {
            throw new UnauthorizedActionException("Cannot submit another user's request");
        }
        if (request.getStatus() != ServiceRequestStatus.DRAFT) {
            throw new IllegalStateException("Only DRAFT requests can be submitted");
        }

        request.setStatus(ServiceRequestStatus.SUBMITTED);
        request = requestRepository.save(request);
        auditService.record(AuditAction.SERVICE_REQUEST_SUBMITTED, AuditModule.SERVICE_PLATFORM,
                "ServiceRequest", String.valueOf(requestId));
        return toResponse(request);
    }

    @Transactional(readOnly = true)
    public Page<ServiceRequestResponse> listMyRequests(Long userId, int page, int size) {
        PageRequest pageable = PageRequest.of(page, Math.min(size, 50), Sort.by("createdAt").descending());
        return requestRepository.findByRequesterIdOrderByCreatedAtDesc(userId, pageable)
                .map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public ServiceRequestResponse getRequest(Long requestId, Long communityId) {
        ServiceRequest request = requestRepository.findById(requestId)
                .orElseThrow(() -> new ResourceNotFoundException("ServiceRequest", requestId));
        if (communityId != null && !request.getCommunity().getId().equals(communityId)) {
            throw new UnauthorizedActionException("Cannot access requests from another community");
        }
        ServiceRequestResponse resp = toResponse(request);
        workOrderRepository.findByServiceRequestId(requestId)
                .ifPresent(wo -> resp.setWorkOrder(toWorkOrderResponse(wo)));
        return resp;
    }

    @Transactional(readOnly = true)
    public Page<ServiceRequestResponse> listAllRequests(Long communityId, String status, int page, int size) {
        PageRequest pageable = PageRequest.of(page, Math.min(size, 50), Sort.by("createdAt").descending());
        if (status != null && !status.isBlank()) {
            return requestRepository.findByCommunityIdAndStatus(communityId,
                    parseEnum(ServiceRequestStatus.class, status), pageable).map(this::toResponse);
        }
        return requestRepository.findByCommunityIdOrderByCreatedAtDesc(communityId, pageable)
                .map(this::toResponse);
    }

    @Transactional
    public ServiceRequestResponse assignProvider(Long requestId, AssignProviderRequest req) {
        ServiceRequest request = requestRepository.findById(requestId)
                .orElseThrow(() -> new ResourceNotFoundException("ServiceRequest", requestId));

        if (request.getStatus() != ServiceRequestStatus.SUBMITTED
                && request.getStatus() != ServiceRequestStatus.MATCHING) {
            throw new IllegalStateException("Request must be in SUBMITTED or MATCHING status to assign");
        }

        ServiceProvider provider = providerRepository.findById(req.getProviderId())
                .orElseThrow(() -> new ResourceNotFoundException("ServiceProvider", req.getProviderId()));

        if (provider.getVerificationStatus() != VerificationStatus.VERIFIED) {
            throw new IllegalArgumentException("Provider must be verified");
        }
        if (provider.getCommunity() != null
                && request.getCommunity() != null
                && !Objects.equals(provider.getCommunity().getId(), request.getCommunity().getId())) {
            throw new UnauthorizedActionException("Provider does not belong to the request's community");
        }

        return completeProviderAssignment(request, provider, req.getOfferingId(), null, null);
    }

    /**
     * Automatically selects and assigns the best-scoring VERIFIED provider offering the requested
     * category in the request's community, honoring available schedule slots on preferredDate.
     */
    @Transactional
    public ServiceRequestResponse autoAssignProvider(Long requestId) {
        ServiceRequest request = requestRepository.findById(requestId)
                .orElseThrow(() -> new ResourceNotFoundException("ServiceRequest", requestId));

        if (request.getStatus() != ServiceRequestStatus.SUBMITTED
                && request.getStatus() != ServiceRequestStatus.MATCHING) {
            throw new IllegalStateException("Request must be in SUBMITTED or MATCHING status to auto-assign");
        }
        if (request.getCommunity() == null || request.getCategory() == null) {
            throw new IllegalStateException("Request must have community and category to auto-assign");
        }

        List<ProviderServiceOffering> offerings = offeringRepository
                .findVerifiedByCategoryAndCommunity(
                        request.getCategory().getId(),
                        request.getCommunity().getId(),
                        PageRequest.of(0, 50))
                .getContent();

        if (offerings.isEmpty()) {
            throw new IllegalStateException("No verified providers offering "
                    + request.getCategory().getName() + " in community " + request.getCommunity().getId());
        }

        Map<Long, ServiceProvider> providerById = new LinkedHashMap<>();
        Map<Long, ProviderServiceOffering> bestOfferingByProvider = new LinkedHashMap<>();
        for (ProviderServiceOffering offering : offerings) {
            ServiceProvider provider = offering.getProvider();
            if (provider == null || provider.getVerificationStatus() != VerificationStatus.VERIFIED) {
                continue;
            }
            providerById.putIfAbsent(provider.getId(), provider);
            bestOfferingByProvider.merge(provider.getId(), offering, (a, b) -> {
                if (a.getBasePrice() == null) return b;
                if (b.getBasePrice() == null) return a;
                return a.getBasePrice().compareTo(b.getBasePrice()) <= 0 ? a : b;
            });
        }

        if (providerById.isEmpty()) {
            throw new IllegalStateException("No verified providers found for category " + request.getCategory().getName());
        }

        List<ServiceProvider> rankedProviders;
        if (recommendationEngine != null) {
            List<ProviderMatchScoreDto> rankedScores = recommendationEngine.rankProviders(new ArrayList<>(providerById.values()));
            rankedProviders = new ArrayList<>();
            for (ProviderMatchScoreDto score : rankedScores) {
                ServiceProvider sp = providerById.get(score.getProviderId());
                if (sp != null) rankedProviders.add(sp);
            }
        } else {
            rankedProviders = providerById.values().stream()
                    .sorted(Comparator.comparing(
                                    (ServiceProvider p) -> p.getAvgRating() != null ? p.getAvgRating().doubleValue() : 3.0,
                                    Comparator.reverseOrder())
                            .thenComparing(
                                    p -> p.getTotalJobsCompleted() != null ? p.getTotalJobsCompleted() : 0,
                                    Comparator.reverseOrder()))
                    .toList();
        }

        ServiceProvider chosenProvider = null;
        AvailableSlotDto matchedSlot = null;
        if (schedulingEngine != null && request.getPreferredDate() != null) {
            boolean anyScheduleConfigured = false;
            for (ServiceProvider candidate : rankedProviders) {
                List<AvailableSlotDto> slots = schedulingEngine.getAvailableSlots(candidate.getId(), request.getPreferredDate());
                if (!slots.isEmpty()) {
                    anyScheduleConfigured = true;
                }
                AvailableSlotDto open = pickMatchingSlot(slots, request.getPreferredTimeSlot());
                if (open != null) {
                    chosenProvider = candidate;
                    matchedSlot = open;
                    break;
                }
            }
            if (chosenProvider == null) {
                if (anyScheduleConfigured) {
                    throw new IllegalStateException("No verified provider has an available slot on " + request.getPreferredDate());
                }
                chosenProvider = rankedProviders.get(0);
            }
        } else {
            chosenProvider = rankedProviders.get(0);
        }

        ProviderServiceOffering chosenOffering = bestOfferingByProvider.get(chosenProvider.getId());
        LocalDateTime scheduledStart = matchedSlot != null
                ? LocalDateTime.of(request.getPreferredDate(), matchedSlot.getStartTime())
                : null;
        LocalDateTime scheduledEnd = matchedSlot != null
                ? LocalDateTime.of(request.getPreferredDate(), matchedSlot.getEndTime())
                : null;

        return completeProviderAssignment(
                request,
                chosenProvider,
                chosenOffering != null ? chosenOffering.getId() : null,
                scheduledStart,
                scheduledEnd);
    }

    private AvailableSlotDto pickMatchingSlot(List<AvailableSlotDto> slots, String preferredTimeSlot) {
        List<AvailableSlotDto> available = slots.stream().filter(s -> Boolean.TRUE.equals(s.getIsAvailable())).toList();
        if (available.isEmpty()) {
            return null;
        }
        if (preferredTimeSlot != null && !preferredTimeSlot.isBlank()) {
            for (AvailableSlotDto slot : available) {
                if (slot.getStartTime() != null && preferredTimeSlot.contains(slot.getStartTime().toString())) {
                    return slot;
                }
            }
        }
        return available.get(0);
    }

    private ServiceRequestResponse completeProviderAssignment(
            ServiceRequest request,
            ServiceProvider provider,
            Long offeringId,
            LocalDateTime scheduledStart,
            LocalDateTime scheduledEnd) {
        request.setAssignedProvider(provider);
        if (offeringId != null) {
            ProviderServiceOffering offering = offeringRepository.findById(offeringId)
                    .orElseThrow(() -> new ResourceNotFoundException("ProviderServiceOffering", offeringId));
            request.setAssignedOffering(offering);
            request.setEstimatedCost(offering.getBasePrice());
        }
        request.setStatus(ServiceRequestStatus.ASSIGNED);
        request = requestRepository.save(request);

        WorkOrder workOrder = WorkOrder.builder()
                .serviceRequest(request)
                .provider(provider)
                .community(request.getCommunity())
                .scheduledStart(scheduledStart)
                .scheduledEnd(scheduledEnd)
                .status(scheduledStart != null ? WorkOrderStatus.SCHEDULED : WorkOrderStatus.CREATED)
                .build();
        workOrderRepository.save(workOrder);

        auditService.record(AuditAction.SERVICE_REQUEST_ASSIGNED, AuditModule.SERVICE_PLATFORM,
                "ServiceRequest", String.valueOf(request.getId()));
        return toResponse(request);
    }

    @Transactional
    public ServiceRequestResponse cancelRequest(Long requestId, Long userId, String reason) {
        ServiceRequest request = requestRepository.findById(requestId)
                .orElseThrow(() -> new ResourceNotFoundException("ServiceRequest", requestId));

        if (!request.getRequester().getId().equals(userId)) {
            throw new UnauthorizedActionException("Cannot cancel another user's request");
        }

        if (!CANCELLABLE.contains(request.getStatus())) {
            throw new IllegalStateException("Cannot cancel a request in status: " + request.getStatus());
        }

        request.setStatus(ServiceRequestStatus.CANCELLED);
        request.setCancellationReason(reason);
        request = requestRepository.save(request);

        auditService.record(AuditAction.SERVICE_REQUEST_CANCELLED, AuditModule.SERVICE_PLATFORM,
                "ServiceRequest", String.valueOf(requestId));
        return toResponse(request);
    }

    private ServiceProvider resolveProviderForUser(Long userId, Long communityId) {
        if (communityId != null) {
            var scoped = providerRepository.findByUserIdAndCommunityId(userId, communityId);
            if (scoped.isPresent()) {
                return scoped.get();
            }
        }
        List<ServiceProvider> profiles = providerRepository.findAllByUserId(userId);
        if (profiles != null && !profiles.isEmpty()) {
            return profiles.get(0);
        }
        return providerRepository.findByUserId(userId)
                .orElseThrow(() -> new ResourceNotFoundException("ServiceProvider", userId));
    }

    @Transactional(readOnly = true)
    public Page<ServiceRequestResponse> listRequestsForProvider(Long userId, int page, int size) {
        return listRequestsForProvider(userId, null, page, size);
    }

    @Transactional(readOnly = true)
    public Page<ServiceRequestResponse> listRequestsForProvider(Long userId, Long communityId, int page, int size) {
        PageRequest pageable = PageRequest.of(page, Math.min(size, 50), Sort.by("createdAt").descending());
        List<ServiceRequestStatus> activeStatuses = List.of(ServiceRequestStatus.ASSIGNED, ServiceRequestStatus.IN_PROGRESS);
        if (communityId != null) {
            ServiceProvider provider = providerRepository.findByUserIdAndCommunityId(userId, communityId)
                    .orElseThrow(() -> new ResourceNotFoundException("ServiceProvider", userId));
            return requestRepository.findByAssignedProviderIdAndStatusIn(provider.getId(), activeStatuses, pageable)
                    .map(this::toResponse);
        }
        List<ServiceProvider> profiles = providerRepository.findAllByUserId(userId);
        if (profiles != null && !profiles.isEmpty()) {
            List<Long> providerIds = profiles.stream().map(ServiceProvider::getId).toList();
            return requestRepository.findByAssignedProviderIdInAndStatusIn(providerIds, activeStatuses, pageable)
                    .map(this::toResponse);
        }
        ServiceProvider provider = providerRepository.findByUserId(userId)
                .orElseThrow(() -> new ResourceNotFoundException("ServiceProvider", userId));
        return requestRepository.findByAssignedProviderIdAndStatusIn(provider.getId(), activeStatuses, pageable)
                .map(this::toResponse);
    }

    @Transactional
    public ServiceRequestResponse acceptRequest(Long requestId, Long userId) {
        ServiceRequest request = requestRepository.findById(requestId)
                .orElseThrow(() -> new ResourceNotFoundException("ServiceRequest", requestId));

        Long communityId = request.getCommunity() != null ? request.getCommunity().getId() : null;
        ServiceProvider provider = resolveProviderForUser(userId, communityId);

        if (request.getAssignedProvider() == null) {
            throw new UnauthorizedActionException("This request is not assigned to any provider");
        }

        if (!request.getAssignedProvider().getId().equals(provider.getId())) {
            throw new UnauthorizedActionException("This request is not assigned to you");
        }

        request.setStatus(ServiceRequestStatus.IN_PROGRESS);
        request = requestRepository.save(request);
        return toResponse(request);
    }

    @Transactional
    public ServiceRequestResponse declineRequest(Long requestId, Long userId) {
        ServiceRequest request = requestRepository.findById(requestId)
                .orElseThrow(() -> new ResourceNotFoundException("ServiceRequest", requestId));

        Long communityId = request.getCommunity() != null ? request.getCommunity().getId() : null;
        ServiceProvider provider = resolveProviderForUser(userId, communityId);

        if (request.getAssignedProvider() == null) {
            throw new UnauthorizedActionException("This request is not assigned to any provider");
        }

        if (!request.getAssignedProvider().getId().equals(provider.getId())) {
            throw new UnauthorizedActionException("This request is not assigned to you");
        }

        request.setAssignedProvider(null);
        request.setAssignedOffering(null);
        request.setStatus(ServiceRequestStatus.SUBMITTED);
        request = requestRepository.save(request);

        workOrderRepository.findByServiceRequestId(requestId).ifPresent(workOrderRepository::delete);

        return toResponse(request);
    }

    private ServiceRequestResponse toResponse(ServiceRequest r) {
        return ServiceRequestResponse.builder()
                .id(r.getId())
                .requesterId(r.getRequester() != null ? r.getRequester().getId() : null)
                .requesterName(r.getRequester() != null ? r.getRequester().getFullName() : null)
                .categoryId(r.getCategory() != null ? r.getCategory().getId() : null)
                .categoryName(r.getCategory() != null ? r.getCategory().getName() : null)
                .domainName(r.getCategory() != null && r.getCategory().getDomain() != null
                        ? r.getCategory().getDomain().getName() : null)
                .title(r.getTitle())
                .description(r.getDescription())
                .preferredDate(r.getPreferredDate())
                .preferredTimeSlot(r.getPreferredTimeSlot())
                .address(r.getAddress())
                .urgency(r.getUrgency() != null ? r.getUrgency().name() : null)
                .status(r.getStatus().name())
                .assignedProviderId(r.getAssignedProvider() != null ? r.getAssignedProvider().getId() : null)
                .assignedProviderName(r.getAssignedProvider() != null && r.getAssignedProvider().getUser() != null
                        ? r.getAssignedProvider().getUser().getFullName() : null)
                .assignedOfferingId(r.getAssignedOffering() != null ? r.getAssignedOffering().getId() : null)
                .estimatedCost(r.getEstimatedCost())
                .actualCost(r.getActualCost())
                .customFieldValues(r.getCustomFieldValues())
                .attachments(r.getAttachments())
                .cancellationReason(r.getCancellationReason())
                .createdAt(r.getCreatedAt())
                .updatedAt(r.getUpdatedAt())
                .build();
    }

    private WorkOrderResponse toWorkOrderResponse(WorkOrder wo) {
        return WorkOrderResponse.builder()
                .id(wo.getId())
                .serviceRequestId(wo.getServiceRequest() != null ? wo.getServiceRequest().getId() : null)
                .providerId(wo.getProvider() != null ? wo.getProvider().getId() : null)
                .providerName(wo.getProvider() != null && wo.getProvider().getUser() != null
                        ? wo.getProvider().getUser().getFullName() : null)
                .status(wo.getStatus().name())
                .scheduledStart(wo.getScheduledStart())
                .scheduledEnd(wo.getScheduledEnd())
                .actualStart(wo.getActualStart())
                .actualEnd(wo.getActualEnd())
                .notes(wo.getNotes())
                .checklistItems(wo.getChecklistItems())
                .materialsUsed(wo.getMaterialsUsed())
                .beforePhotos(wo.getBeforePhotos())
                .afterPhotos(wo.getAfterPhotos())
                .residentSignoff(wo.isResidentSignoff())
                .residentSignoffAt(wo.getResidentSignoffAt())
                .providerSignoff(wo.isProviderSignoff())
                .providerSignoffAt(wo.getProviderSignoffAt())
                .invoiceId(wo.getInvoice() != null ? wo.getInvoice().getId() : null)
                .createdAt(wo.getCreatedAt())
                .updatedAt(wo.getUpdatedAt())
                .build();
    }

    private <E extends Enum<E>> E parseEnum(Class<E> enumClass, String value) {
        try {
            return Enum.valueOf(enumClass, value.toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid " + enumClass.getSimpleName() + ": " + value);
        }
    }
}
