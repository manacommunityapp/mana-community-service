package com.manacommunity.api.platform.policy;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ResourceAccessPolicyRepository extends JpaRepository<ResourceAccessPolicy, Long> {
    Optional<ResourceAccessPolicy> findByResourceTypeAndResourceId(String resourceType, Long resourceId);
    List<ResourceAccessPolicy> findByOwnerCommunityId(Long ownerCommunityId);
    List<ResourceAccessPolicy> findByVisibilityTierAndResourceType(String visibilityTier, String resourceType);
}
