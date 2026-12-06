package com.manacommunity.api.visitor.guestpass;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface GuestEntryScanRepository extends JpaRepository<GuestEntryScan, Long> {
    long countByPassIdAndScannedAtBetween(Long passId, java.time.LocalDateTime from, java.time.LocalDateTime to);

    List<GuestEntryScan> findByPassIdOrderByScannedAtDesc(Long passId);
}
