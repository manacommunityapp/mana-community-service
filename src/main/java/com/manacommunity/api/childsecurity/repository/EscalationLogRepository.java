package com.manacommunity.api.childsecurity.repository;

import com.manacommunity.api.childsecurity.entity.EscalationLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface EscalationLogRepository extends JpaRepository<EscalationLog, Long> {
    List<EscalationLog> findByExitRequestIdOrderByAttemptNumber(Long exitRequestId);
    List<EscalationLog> findByExitRequestIdIn(Collection<Long> exitRequestIds);
    Optional<EscalationLog> findFirstByIvrCallSidOrderByIdDesc(String ivrCallSid);
}
