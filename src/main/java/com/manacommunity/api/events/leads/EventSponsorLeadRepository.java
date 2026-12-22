package com.manacommunity.api.events.leads;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface EventSponsorLeadRepository extends JpaRepository<EventSponsorLead, Long> {
    Optional<EventSponsorLead> findBySponsorIdAndUserId(Long sponsorId, Long userId);

    List<EventSponsorLead> findTop500BySponsorIdOrderByCreatedAtDesc(Long sponsorId);
}
