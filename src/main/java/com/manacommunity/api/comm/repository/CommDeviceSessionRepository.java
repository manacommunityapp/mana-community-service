package com.manacommunity.api.comm.repository;

import com.manacommunity.api.comm.entity.CommDeviceSession;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CommDeviceSessionRepository extends JpaRepository<CommDeviceSession, UUID> {

    Optional<CommDeviceSession> findByUserIdAndDeviceId(Long userId, String deviceId);

    List<CommDeviceSession> findByUserIdAndIsActiveTrue(Long userId);

    List<CommDeviceSession> findByUserIdInAndIsActiveTrue(List<Long> userIds);
}
