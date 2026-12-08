package com.manacommunity.api.serviceplatform.interiors.repository;

import com.manacommunity.api.serviceplatform.interiors.entity.InteriorSiteVisit;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface InteriorSiteVisitRepository extends JpaRepository<InteriorSiteVisit, Long> {
    List<InteriorSiteVisit> findByServiceRequestIdOrderByScheduledDateAscIdAsc(Long serviceRequestId);

    List<InteriorSiteVisit> findByProviderIdInOrderByScheduledDateAscIdAsc(List<Long> providerIds);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT v FROM InteriorSiteVisit v WHERE v.id = :id AND v.serviceRequest.id = :requestId")
    Optional<InteriorSiteVisit> lockByIdAndServiceRequestId(@Param("id") Long id, @Param("requestId") Long requestId);
}
