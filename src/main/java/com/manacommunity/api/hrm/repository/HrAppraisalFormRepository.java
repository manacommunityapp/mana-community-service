package com.manacommunity.api.hrm.repository;
import com.manacommunity.api.hrm.entity.HrAppraisalForm;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
public interface HrAppraisalFormRepository extends JpaRepository<HrAppraisalForm, Long> {
    Optional<HrAppraisalForm> findByEmployeeIdAndAppraisalCycleId(Long employeeId, Long cycleId);
    @EntityGraph(attributePaths = {"employee", "appraisalCycle", "reviewer"})
    List<HrAppraisalForm> findByAppraisalCycleId(Long cycleId);
    @EntityGraph(attributePaths = {"employee", "appraisalCycle", "reviewer"})
    List<HrAppraisalForm> findByReviewerIdAndStatus(Long reviewerId, String status);
}
