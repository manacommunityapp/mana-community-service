package com.manacommunity.api.fresh.manifest.repository;

import com.manacommunity.api.fresh.manifest.model.FreshDeliveryRoute;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;

@Repository
public interface FreshDeliveryRouteRepository extends JpaRepository<FreshDeliveryRoute, Long> {

    List<FreshDeliveryRoute> findByDeliveryDateAndStatus(
            LocalDate date, FreshDeliveryRoute.RouteStatus status);

    List<FreshDeliveryRoute> findByAgentUserIdAndDeliveryDate(Long agentUserId, LocalDate date);

    List<FreshDeliveryRoute> findByFulfilmentLocationIdAndDeliveryDate(Long locationId, LocalDate date);
}
