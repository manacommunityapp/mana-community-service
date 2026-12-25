package com.manacommunity.api.repository;

import com.manacommunity.api.model.CposCrmPrelaunchRegistration;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface CposCrmPrelaunchRegistrationRepository extends JpaRepository<CposCrmPrelaunchRegistration, Long> {
    List<CposCrmPrelaunchRegistration> findByCommunityIdOrderByCreatedAtDesc(Long communityId);
    Optional<CposCrmPrelaunchRegistration> findByIdAndCommunityId(Long id, Long communityId);
}
