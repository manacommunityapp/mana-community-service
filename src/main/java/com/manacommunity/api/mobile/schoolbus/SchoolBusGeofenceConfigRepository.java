package com.manacommunity.api.mobile.schoolbus;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface SchoolBusGeofenceConfigRepository extends JpaRepository<SchoolBusGeofenceConfig, Long> {
    Optional<SchoolBusGeofenceConfig> findByBusIdAndUserId(Long busId, Long userId);
}
