package com.manacommunity.api.comm.repository;

import com.manacommunity.api.comm.entity.CommMessageEditHistory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface CommMessageEditHistoryRepository extends JpaRepository<CommMessageEditHistory, UUID> {

    List<CommMessageEditHistory> findByMessageIdOrderByEditedAtDesc(UUID messageId);
}
