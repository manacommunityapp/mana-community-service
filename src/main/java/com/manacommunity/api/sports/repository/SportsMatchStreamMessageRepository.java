package com.manacommunity.api.sports.repository;

import com.manacommunity.api.sports.model.SportsMatchStreamMessage;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SportsMatchStreamMessageRepository extends JpaRepository<SportsMatchStreamMessage, Long> {
    List<SportsMatchStreamMessage> findTop100ByStreamIdOrderByIdDesc(Long streamId);
}
