package com.manacommunity.api.health.repository;

import com.manacommunity.api.health.entity.HealthHomecareBooking;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface HealthHomecareBookingRepository extends JpaRepository<HealthHomecareBooking, Long> {
    List<HealthHomecareBooking> findByTenantIdAndResidentUserIdOrderByCreatedAtDesc(Long tenantId, Long residentUserId);
    List<HealthHomecareBooking> findByTenantIdAndProviderIdInOrderByCreatedAtDesc(Long tenantId, List<Long> providerIds);
    Optional<HealthHomecareBooking> findByBookingUuid(UUID bookingUuid);
}
