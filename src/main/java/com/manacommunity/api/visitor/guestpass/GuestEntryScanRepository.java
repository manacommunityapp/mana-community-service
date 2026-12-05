package com.manacommunity.api.visitor.guestpass;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface GuestEntryScanRepository extends JpaRepository<GuestEntryScan, Long> {
    List<GuestEntryScan> findByPassIdOrderByScannedAtDesc(Long passId);
}
