package com.manacommunity.api.healthguard.repository;

import com.manacommunity.api.healthguard.entity.WearableProviderConnection;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface WearableProviderConnectionRepository extends JpaRepository<WearableProviderConnection, Long> {
    List<WearableProviderConnection> findByUserIdOrderByProviderAsc(Long userId);
    Optional<WearableProviderConnection> findByUserIdAndProvider(Long userId, String provider);
    List<WearableProviderConnection> findByProviderAndExternalUserId(String provider, String externalUserId);
}
