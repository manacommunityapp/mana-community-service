package com.manacommunity.api.patrol.repository;

import com.manacommunity.api.patrol.entity.PatrolBreachIncident;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PatrolBreachIncidentRepository extends JpaRepository<PatrolBreachIncident, Long> {
    List<PatrolBreachIncident> findByCommunityIdAndEscalationStatus(Long communityId, String escalationStatus);
}
