package com.manacommunity.api.visitor.guestpass;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface GuestEntryPassRepository extends JpaRepository<GuestEntryPass, Long> {
    List<GuestEntryPass> findByCommunityIdOrderByCreatedAtDesc(Long communityId);

    List<GuestEntryPass> findByCommunityIdAndResidentIdOrderByCreatedAtDesc(Long communityId, Long residentId);

    Optional<GuestEntryPass> findByCommunityIdAndPassCode(Long communityId, String passCode);

    List<GuestEntryPass> findByCommunityIdAndRecurringTrueAndStatus(Long communityId, String status);
}
