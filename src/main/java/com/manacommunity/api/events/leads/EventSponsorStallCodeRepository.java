package com.manacommunity.api.events.leads;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface EventSponsorStallCodeRepository extends JpaRepository<EventSponsorStallCode, Long> {
    Optional<EventSponsorStallCode> findByCode(String code);
}
