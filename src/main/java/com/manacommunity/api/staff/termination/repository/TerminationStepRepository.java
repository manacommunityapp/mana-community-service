package com.manacommunity.api.staff.termination.repository;

import com.manacommunity.api.staff.termination.entity.TerminationStep;
import com.manacommunity.api.staff.enums.TerminationStepType;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface TerminationStepRepository extends JpaRepository<TerminationStep, Long> {
    List<TerminationStep> findByRequestIdOrderByIdAsc(Long requestId);
    Optional<TerminationStep> findByRequestIdAndStepType(Long requestId, TerminationStepType stepType);
}
