package com.manacommunity.api.health.repository;

import com.manacommunity.api.health.entity.HealthLabPackage;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface HealthLabPackageRepository extends JpaRepository<HealthLabPackage, Long> {
    List<HealthLabPackage> findByTenantIdAndProviderIdInAndIsActiveTrueOrderByIdDesc(Long tenantId, List<Long> providerIds);
    List<HealthLabPackage> findByTenantIdAndProviderIdInOrderByIdDesc(Long tenantId, List<Long> providerIds);
    long countByProviderIdAndIsActiveTrue(Long providerId);
}
