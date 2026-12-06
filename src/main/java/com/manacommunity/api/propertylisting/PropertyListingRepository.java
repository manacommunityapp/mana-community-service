package com.manacommunity.api.propertylisting;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PropertyListingRepository extends JpaRepository<PropertyListing, Long> {

    List<PropertyListing> findByCommunityIdAndStatusOrderByCreatedAtDesc(Long communityId, PropertyListing.Status status);

    List<PropertyListing> findByCommunityIdAndOwnerIdOrderByCreatedAtDesc(Long communityId, Long ownerId);
}
