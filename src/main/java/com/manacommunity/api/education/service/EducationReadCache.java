package com.manacommunity.api.education.service;

import com.manacommunity.api.education.config.EducationCacheConfig;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * Redis-backed read-through cache for high-read education timetables and academic calendars.
 * Always invoked AFTER caller authorization checks in the parent service so cache hits
 * never bypass membership or section access controls.
 */
@Component
@RequiredArgsConstructor
public class EducationReadCache {
    private final JdbcTemplate jdbc;

    @Cacheable(cacheNames = EducationCacheConfig.CACHE_CALENDAR, key = "#institutionId + ':' + #communityId")
    public List<Map<String, Object>> loadCalendar(long institutionId, long communityId) {
        return jdbc.queryForList(
                "SELECT * FROM manacommunity.education_calendar_events WHERE institution_id=? AND community_id=? ORDER BY id DESC",
                institutionId, communityId);
    }

    @CacheEvict(cacheNames = EducationCacheConfig.CACHE_CALENDAR, key = "#institutionId + ':' + #communityId")
    public void evictCalendar(long institutionId, long communityId) {
        // Handled by Spring Cache AOP.
    }

    @Cacheable(
            cacheNames = EducationCacheConfig.CACHE_TIMETABLE,
            key = "#institutionId + ':' + #communityId + ':' + #sectionId + ':' + (#yearId == null ? 'ALL' : #yearId)"
    )
    public List<Map<String, Object>> loadTimetable(long institutionId, long communityId, long sectionId, Long yearId) {
        String sql = "SELECT t.*,s.name AS section_name,c.name AS course_name,u.full_name AS teacher_name " +
                "FROM manacommunity.education_timetable_entries t " +
                "JOIN manacommunity.education_sections s ON s.id=t.section_id AND s.community_id=t.community_id " +
                "JOIN manacommunity.education_courses c ON c.id=t.course_id AND c.community_id=t.community_id " +
                "JOIN manacommunity.app_user u ON u.id=t.teacher_user_id " +
                "WHERE t.institution_id=? AND t.community_id=? AND t.section_id=? AND t.active=true";
        if (yearId != null) {
            return jdbc.queryForList(sql + " AND t.academic_year_id=? ORDER BY t.day_of_week,t.starts_at",
                    institutionId, communityId, sectionId, yearId);
        }
        return jdbc.queryForList(sql + " ORDER BY t.academic_year_id DESC,t.day_of_week,t.starts_at",
                institutionId, communityId, sectionId);
    }

    @CacheEvict(cacheNames = EducationCacheConfig.CACHE_TIMETABLE, allEntries = true)
    public void evictTimetables() {
        // Handled by Spring Cache AOP.
    }
}
