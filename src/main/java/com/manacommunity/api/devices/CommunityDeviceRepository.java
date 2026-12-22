package com.manacommunity.api.devices;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface CommunityDeviceRepository extends JpaRepository<CommunityDevice, Long> {

    Optional<CommunityDevice> findByCommunityIdAndDeviceId(Long communityId, String deviceId);

    Optional<CommunityDevice> findByIdAndCommunityId(Long id, Long communityId);

    /** One tablet can have been set up in more than one society; the secret tells them apart. */
    List<CommunityDevice> findByDeviceId(String deviceId);

    List<CommunityDevice> findByCommunityIdOrderByCreatedAtDesc(Long communityId);
}
