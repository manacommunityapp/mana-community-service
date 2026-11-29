package com.manacommunity.api.staff.service;

import com.manacommunity.api.staff.entity.ShiftDefinition;
import com.manacommunity.api.staff.repository.ShiftDefinitionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.time.LocalTime;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class ShiftMatchingService {

    private final ShiftDefinitionRepository shiftDefinitionRepository;

    public enum PunchStatus { ON_TIME, LATE, HALF_DAY, ABSENT }

    public PunchStatus resolvePunchStatus(Long communityId, LocalTime punchInTime, Long shiftDefinitionId) {
        Optional<ShiftDefinition> opt = shiftDefinitionRepository.findById(shiftDefinitionId);
        if (opt.isEmpty()) return PunchStatus.ABSENT;
        ShiftDefinition shift = opt.get();
        long minutesLate = java.time.Duration.between(shift.getShiftStart(), punchInTime).toMinutes();
        if (minutesLate <= 0) return PunchStatus.ON_TIME;
        if (minutesLate <= shift.getLateThresholdMinutes()) return PunchStatus.LATE;
        if (minutesLate <= shift.getAbsentThresholdMinutes()) return PunchStatus.HALF_DAY;
        return PunchStatus.ABSENT;
    }

    public ShiftDefinition findShiftForStaff(Long communityId, Long staffId) {
        return shiftDefinitionRepository.findByCommunityIdAndIsActiveTrue(communityId)
                .stream().findFirst().orElse(null);
    }
}
