package com.manacommunity.api.privacy;

import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.platform.privacy.HealthDataAccessLogRepository;
import com.manacommunity.platform.privacy.HealthDataAccessLogger.HealthDataAccessLog;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** Shows patients who has opened their health records. */
@Service
@RequiredArgsConstructor
public class HealthAccessLogService {

    public record Entry(Long id, String accessorName, boolean byPatient, String recordType, OffsetDateTime accessedAt) {
    }

    private final HealthDataAccessLogRepository log;
    private final AppUserRepository users;

    @Transactional(readOnly = true)
    public List<Entry> forPatient(Long patientUserId) {
        List<HealthDataAccessLog> rows = log.findTop100BySubjectUserIdOrderByAccessedAtDesc(patientUserId);
        Map<Long, String> names = users.findAllById(rows.stream().map(HealthDataAccessLog::getAccessorId).distinct().toList())
                .stream().collect(Collectors.toMap(AppUser::getId, AppUser::getFullName));
        return rows.stream()
                .map(row -> new Entry(row.getId(), names.getOrDefault(row.getAccessorId(), "Former member"),
                        patientUserId.equals(row.getAccessorId()), row.getRecordType(), row.getAccessedAt()))
                .toList();
    }
}
