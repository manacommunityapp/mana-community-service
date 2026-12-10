package com.manacommunity.api.finance.schedule;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;

public interface FinanceReportScheduleRepository extends JpaRepository<FinanceReportSchedule, Long> {

    List<FinanceReportSchedule> findByCommunityIdOrderByIdAsc(Long communityId);

    List<FinanceReportSchedule> findByNextSendOnLessThanEqual(LocalDate day);

    boolean existsByCommunityIdAndReportAndRecipientId(Long communityId, String report, Long recipientId);
}
