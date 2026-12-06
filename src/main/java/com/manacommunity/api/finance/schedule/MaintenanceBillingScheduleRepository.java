package com.manacommunity.api.finance.schedule;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface MaintenanceBillingScheduleRepository extends JpaRepository<MaintenanceBillingSchedule, Long> {
    Optional<MaintenanceBillingSchedule> findByCommunityId(Long communityId);

    List<MaintenanceBillingSchedule> findByEnabledTrue();
}
