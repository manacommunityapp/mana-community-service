package com.manacommunity.api.hrm.repository;
import com.manacommunity.api.hrm.entity.HrInterview;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
public interface HrInterviewRepository extends JpaRepository<HrInterview, Long> {
    @EntityGraph(attributePaths = {"applicant", "interviewer"})
    List<HrInterview> findByApplicantId(Long applicantId);
    List<HrInterview> findByOrganizationIdAndInterviewerId(Long orgId, Long interviewerId);
}
