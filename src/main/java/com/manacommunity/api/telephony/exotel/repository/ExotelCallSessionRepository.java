package com.manacommunity.api.telephony.exotel.repository;

import com.manacommunity.api.telephony.exotel.entity.ExotelCallSession;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ExotelCallSessionRepository extends JpaRepository<ExotelCallSession, Long> {
    Optional<ExotelCallSession> findByCallSid(String callSid);
    List<ExotelCallSession> findTop50ByCommunityIdOrderByCreatedAtDesc(Long communityId);
    long countByStatus(String status);
}
