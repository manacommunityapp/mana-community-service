package com.manacommunity.api.serviceplatform.repository;

import com.manacommunity.api.serviceplatform.entity.ServiceRequest;
import com.manacommunity.api.serviceplatform.entity.enums.ServiceRequestStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ServiceRequestRepository extends JpaRepository<ServiceRequest, Long> {

    List<ServiceRequest> findByCommunityId(Long communityId);

    Page<ServiceRequest> findByRequesterIdOrderByCreatedAtDesc(Long requesterId, Pageable pageable);

    List<ServiceRequest> findByRequesterIdAndCategorySlugOrderByCreatedAtDesc(Long requesterId, String slug);

    Page<ServiceRequest> findByCommunityIdAndStatus(Long communityId,
                                                     ServiceRequestStatus status,
                                                     Pageable pageable);

    Page<ServiceRequest> findByCommunityIdOrderByCreatedAtDesc(Long communityId, Pageable pageable);

    Page<ServiceRequest> findByAssignedProviderIdAndStatusIn(Long providerId,
                                                              List<ServiceRequestStatus> statuses,
                                                              Pageable pageable);

    Page<ServiceRequest> findByAssignedProviderIdInAndStatusIn(List<Long> providerIds,
                                                                List<ServiceRequestStatus> statuses,
                                                                Pageable pageable);

    Page<ServiceRequest> findByCategoryIdAndStatus(Long categoryId,
                                                    ServiceRequestStatus status,
                                                    Pageable pageable);
}
