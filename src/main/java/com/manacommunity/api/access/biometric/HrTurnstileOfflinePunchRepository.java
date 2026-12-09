package com.manacommunity.api.access.biometric;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface HrTurnstileOfflinePunchRepository extends JpaRepository<HrTurnstileOfflinePunch, String> {
}
