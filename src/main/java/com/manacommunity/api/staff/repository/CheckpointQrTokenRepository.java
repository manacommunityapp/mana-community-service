package com.manacommunity.api.staff.repository;

import com.manacommunity.api.staff.entity.CheckpointQrToken;
import org.springframework.data.jpa.repository.JpaRepository;
import java.time.LocalDate;
import java.util.Optional;

public interface CheckpointQrTokenRepository extends JpaRepository<CheckpointQrToken, Long> {
    Optional<CheckpointQrToken> findByCommunityIdAndLocationIdAndTokenDate(Long communityId, Long locationId, LocalDate date);
    Optional<CheckpointQrToken> findByTokenHashAndTokenDate(String tokenHash, LocalDate date);
}
