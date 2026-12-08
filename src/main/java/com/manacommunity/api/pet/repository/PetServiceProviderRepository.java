package com.manacommunity.api.pet.repository;

import com.manacommunity.api.pet.entity.PetServiceProvider;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface PetServiceProviderRepository extends JpaRepository<PetServiceProvider, Long> {

    @Query("""
        SELECT p FROM PetServiceProvider p
         WHERE p.isAvailable = true
           AND (p.community IS NULL OR p.community.id = :communityId)
           AND (:serviceType IS NULL OR UPPER(p.serviceType) = UPPER(:serviceType))
         ORDER BY p.isVerified DESC, p.rating DESC, p.id ASC
        """)
    List<PetServiceProvider> findAvailableForCommunity(
            @Param("communityId") Long communityId,
            @Param("serviceType") String serviceType);
}
