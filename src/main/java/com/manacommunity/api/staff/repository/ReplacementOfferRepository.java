package com.manacommunity.api.staff.repository;

import com.manacommunity.api.staff.entity.ReplacementOffer;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.LocalDateTime;
import java.util.List;

public interface ReplacementOfferRepository extends JpaRepository<ReplacementOffer, Long> {
    List<ReplacementOffer> findByLeaveRequestId(Long leaveRequestId);
    List<ReplacementOffer> findByOfferedToStaffIdAndStatus(Long staffId, String status);
    @Query("SELECT r FROM ReplacementOffer r WHERE r.status = 'PENDING' AND r.offeredAt < :cutoff")
    List<ReplacementOffer> findExpiredPendingOffers(@Param("cutoff") LocalDateTime cutoff);
}
