package com.manacommunity.api.gate.ops;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;

public interface UtilityVehicleEntryRepository extends JpaRepository<UtilityVehicleEntry, Long> {

    List<UtilityVehicleEntry> findByCommunityIdAndExitedAtIsNullOrderByEnteredAtDesc(Long communityId);

    List<UtilityVehicleEntry> findByCommunityIdAndEnteredAtBetweenOrderByEnteredAtDesc(Long communityId, LocalDateTime from, LocalDateTime to);

    boolean existsByCommunityIdAndVehicleNumberAndExitedAtIsNull(Long communityId, String vehicleNumber);
}
