package com.manacommunity.api.access.biometric;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface BiometricKioskDeviceRepository extends JpaRepository<BiometricKioskDevice, Long> {
    Optional<BiometricKioskDevice> findByDeviceIdAndIsActiveTrue(String deviceId);
    List<BiometricKioskDevice> findByCommunityIdAndIsActiveTrue(Long communityId);
}
