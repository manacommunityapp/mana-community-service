package com.manacommunity.api.helpdesk.repository;

import com.manacommunity.api.helpdesk.entity.QrInspectionToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface QrInspectionTokenRepository extends JpaRepository<QrInspectionToken, Long> {

    Optional<QrInspectionToken> findByToken(String token);
}
