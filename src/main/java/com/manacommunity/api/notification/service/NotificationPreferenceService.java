package com.manacommunity.api.notification.service;
import com.manacommunity.api.notification.entity.NotificationPreference;
import com.manacommunity.api.notification.enums.NotificationCategory;
import com.manacommunity.api.notification.enums.NotificationChannel;
import com.manacommunity.api.notification.enums.NotificationPriority;
import com.manacommunity.api.notification.repository.NotificationPreferenceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.time.LocalTime;
@Service
@RequiredArgsConstructor
public class NotificationPreferenceService {
    private final NotificationPreferenceRepository preferenceRepository;
    private static final LocalTime DEFAULT_QUIET_START = LocalTime.of(22, 0);
    private static final LocalTime DEFAULT_QUIET_END = LocalTime.of(7, 0);
    public boolean isAllowed(Long userId, NotificationChannel channel, NotificationCategory category, NotificationPriority priority) {
        if (priority == NotificationPriority.CRITICAL) return true;
        return preferenceRepository.findByUserIdAndChannelAndCategory(userId, channel, category)
                .map(p -> {
                    if (Boolean.TRUE.equals(p.getDndEnabled()) && priority != NotificationPriority.CRITICAL) return false;
                    if (!Boolean.TRUE.equals(p.getEnabled())) return false;
                    if (priority == NotificationPriority.LOW || priority == NotificationPriority.NORMAL) {
                        LocalTime now = LocalTime.now();
                        LocalTime start = p.getQuietHoursStart() != null ? p.getQuietHoursStart() : DEFAULT_QUIET_START;
                        LocalTime end = p.getQuietHoursEnd() != null ? p.getQuietHoursEnd() : DEFAULT_QUIET_END;
                        if (isInQuietHours(now, start, end)) return false;
                    }
                    return true;
                })
                .orElse(true);
    }
    private boolean isInQuietHours(LocalTime now, LocalTime start, LocalTime end) {
        if (start.isAfter(end)) return now.isAfter(start) || now.isBefore(end);
        return now.isAfter(start) && now.isBefore(end);
    }
    public NotificationPreference upsert(Long userId, NotificationChannel channel, NotificationCategory category, boolean enabled) {
        NotificationPreference pref = preferenceRepository.findByUserIdAndChannelAndCategory(userId, channel, category)
                .orElseGet(() -> { NotificationPreference p = new NotificationPreference(); p.setUserId(userId); p.setChannel(channel); p.setCategory(category); return p; });
        pref.setEnabled(enabled);
        return preferenceRepository.save(pref);
    }
}
