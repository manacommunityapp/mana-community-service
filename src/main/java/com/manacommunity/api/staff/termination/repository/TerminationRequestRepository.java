package com.manacommunity.api.staff.termination.repository;

import com.manacommunity.api.staff.termination.entity.TerminationRequest;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface TerminationRequestRepository extends JpaRepository<TerminationRequest, Long> {
    Optional<TerminationRequest> findByStaffIdAndStatusIn(Long staffId, List<String> statuses);
    List<TerminationRequest> findByCommunityIdAndStatus(Long communityId, String status);
}
