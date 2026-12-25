package com.manacommunity.api.education.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.education.security.EducationPermission;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

/**
 * Institution-level School ERP enterprise extensions:
 * - White-label Branding & Custom Domain Microsite configuration
 * - Surveys & Feedback (parents, students, staff)
 * - Holistic Progress Cards (NEP / co-scholastic rubrics & assessments)
 * - Undo & Recovery Centre (soft-delete archive & restore)
 * - Campus CCTV Stream Bridge
 */
@Service
@RequiredArgsConstructor
public class EducationPlatformExtensionService {
    private final JdbcTemplate jdbc;
    private final EducationAccessSupport access;
    private final EducationModuleGateService moduleGate;
    private final ObjectMapper mapper;

    // ================================================================ Branding & White-Label Microsite

    @Transactional(readOnly = true)
    public Map<String, Object> getBranding(UserPrincipal actor, long institutionId) {
        long cid = access.community(actor);
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT institution_id, custom_domain, domain_verified, tagline, about_text,
                       logo_url, banner_url, primary_color, accent_color,
                       facilities_json::text AS facilities_json, highlights_json::text AS highlights_json,
                       admissions_open, admissions_cta_text, contact_email, contact_phone,
                       address, social_links_json::text AS social_links_json, updated_at
                FROM manacommunity.education_institution_branding
                WHERE institution_id = ? AND community_id = ?
                """, institutionId, cid);
        if (rows.isEmpty()) {
            Map<String, Object> def = new LinkedHashMap<>();
            def.put("institution_id", institutionId);
            def.put("primary_color", "#047857");
            def.put("accent_color", "#0f172a");
            def.put("admissions_open", true);
            def.put("admissions_cta_text", "Apply for Admission");
            def.put("facilities", List.of());
            def.put("highlights", List.of());
            def.put("social_links", Map.of());
            return def;
        }
        return enrichBranding(rows.get(0));
    }

    @Transactional
    public Map<String, Object> upsertBranding(UserPrincipal actor, long institutionId, Map<String, Object> body) {
        long cid = access.community(actor);
        access.requireAdmin(actor, institutionId);
        moduleGate.requireModule(institutionId, cid, "BRANDING");
        String domain = blankToNull(body.get("customDomain"));
        if (domain != null) domain = domain.toLowerCase(Locale.ROOT).trim();
        String facilities = toJson(body.getOrDefault("facilities", List.of()), "[]");
        String highlights = toJson(body.getOrDefault("highlights", List.of()), "[]");
        String social = toJson(body.getOrDefault("socialLinks", Map.of()), "{}");
        boolean admissionsOpen = body.get("admissionsOpen") == null || Boolean.parseBoolean(String.valueOf(body.get("admissionsOpen")));

        jdbc.update("""
                INSERT INTO manacommunity.education_institution_branding
                    (institution_id, community_id, custom_domain, tagline, about_text, logo_url, banner_url,
                     primary_color, accent_color, facilities_json, highlights_json, admissions_open,
                     admissions_cta_text, contact_email, contact_phone, address, social_links_json, updated_by, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?::jsonb, ?, ?, ?, ?, ?, ?::jsonb, ?, NOW())
                ON CONFLICT (institution_id) DO UPDATE SET
                    custom_domain = EXCLUDED.custom_domain,
                    tagline = EXCLUDED.tagline,
                    about_text = EXCLUDED.about_text,
                    logo_url = EXCLUDED.logo_url,
                    banner_url = EXCLUDED.banner_url,
                    primary_color = EXCLUDED.primary_color,
                    accent_color = EXCLUDED.accent_color,
                    facilities_json = EXCLUDED.facilities_json,
                    highlights_json = EXCLUDED.highlights_json,
                    admissions_open = EXCLUDED.admissions_open,
                    admissions_cta_text = EXCLUDED.admissions_cta_text,
                    contact_email = EXCLUDED.contact_email,
                    contact_phone = EXCLUDED.contact_phone,
                    address = EXCLUDED.address,
                    social_links_json = EXCLUDED.social_links_json,
                    updated_by = EXCLUDED.updated_by,
                    updated_at = NOW()
                """,
                institutionId, cid, domain,
                blankToNull(body.get("tagline")),
                blankToNull(body.get("aboutText")),
                blankToNull(body.get("logoUrl")),
                blankToNull(body.get("bannerUrl")),
                strOr(body.get("primaryColor"), "#047857"),
                strOr(body.get("accentColor"), "#0f172a"),
                facilities, highlights, admissionsOpen,
                strOr(body.get("admissionsCtaText"), "Apply for Admission"),
                blankToNull(body.get("contactEmail")),
                blankToNull(body.get("contactPhone")),
                blankToNull(body.get("address")),
                social, access.user(actor));
        return getBranding(actor, institutionId);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> publicBrandingByCode(String code) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT i.id AS institution_id, i.code, i.name, i.institution_type, i.city,
                       b.custom_domain, b.domain_verified, b.tagline, b.about_text,
                       b.logo_url, b.banner_url, COALESCE(b.primary_color, '#047857') AS primary_color,
                       COALESCE(b.accent_color, '#0f172a') AS accent_color,
                       b.facilities_json::text AS facilities_json, b.highlights_json::text AS highlights_json,
                       COALESCE(b.admissions_open, TRUE) AS admissions_open,
                       COALESCE(b.admissions_cta_text, 'Apply for Admission') AS admissions_cta_text,
                       b.contact_email, b.contact_phone, b.address, b.social_links_json::text AS social_links_json
                FROM manacommunity.education_institutions i
                LEFT JOIN manacommunity.education_institution_branding b ON b.institution_id = i.id
                WHERE UPPER(i.code) = UPPER(?)
                LIMIT 1
                """, code);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Institution not found");
        return enrichBranding(rows.get(0));
    }

    @Transactional(readOnly = true)
    public Map<String, Object> publicBrandingByDomain(String domain) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT i.id AS institution_id, i.code, i.name, i.institution_type, i.city,
                       b.custom_domain, b.domain_verified, b.tagline, b.about_text,
                       b.logo_url, b.banner_url, b.primary_color, b.accent_color,
                       b.facilities_json::text AS facilities_json, b.highlights_json::text AS highlights_json,
                       b.admissions_open, b.admissions_cta_text, b.contact_email, b.contact_phone,
                       b.address, b.social_links_json::text AS social_links_json
                FROM manacommunity.education_institution_branding b
                JOIN manacommunity.education_institutions i ON i.id = b.institution_id
                WHERE LOWER(b.custom_domain) = LOWER(?)
                LIMIT 1
                """, domain);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No institution mapped to domain");
        return enrichBranding(rows.get(0));
    }

    // ================================================================ Surveys & Feedback

    @Transactional
    public Map<String, Object> createSurvey(UserPrincipal actor, long institutionId, Map<String, Object> body) {
        long cid = access.community(actor);
        access.requireAdmin(actor, institutionId);
        moduleGate.requireModule(institutionId, cid, "SURVEYS");
        String title = requireStr(body.get("title"), "Survey title is required");
        String audience = strOr(body.get("audience"), "ALL").toUpperCase(Locale.ROOT);
        boolean anonymous = Boolean.parseBoolean(String.valueOf(body.getOrDefault("anonymous", false)));
        String questions = toJson(body.getOrDefault("questions", List.of()), "[]");
        String status = strOr(body.get("status"), "OPEN").toUpperCase(Locale.ROOT);
        return jdbc.queryForMap("""
                INSERT INTO manacommunity.education_surveys
                    (institution_id, community_id, title, description, audience, questions_json, anonymous, status, created_by)
                VALUES (?, ?, ?, ?, ?, ?::jsonb, ?, ?, ?)
                RETURNING id, institution_id, title, description, audience, questions_json::text AS questions_json,
                          anonymous, status, created_at
                """, institutionId, cid, title, blankToNull(body.get("description")), audience, questions, anonymous, status, access.user(actor));
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listSurveys(UserPrincipal actor, long institutionId, String audience) {
        long cid = access.community(actor);
        moduleGate.requireModule(institutionId, cid, "SURVEYS");
        String sql = """
                SELECT s.id, s.institution_id, s.title, s.description, s.audience,
                       s.questions_json::text AS questions_json, s.anonymous, s.status, s.created_at,
                       (SELECT COUNT(*) FROM manacommunity.education_survey_responses r WHERE r.survey_id = s.id) AS response_count,
                       (SELECT ROUND(AVG(r.rating)::numeric, 2) FROM manacommunity.education_survey_responses r WHERE r.survey_id = s.id AND r.rating IS NOT NULL) AS avg_rating
                FROM manacommunity.education_surveys s
                WHERE s.institution_id = ? AND s.community_id = ?
                """ + (audience != null && !audience.isBlank() ? " AND (s.audience = 'ALL' OR s.audience = ?)" : "")
                + " ORDER BY s.created_at DESC, s.id DESC LIMIT 100";
        return (audience != null && !audience.isBlank())
                ? jdbc.queryForList(sql, institutionId, cid, audience.toUpperCase(Locale.ROOT))
                : jdbc.queryForList(sql, institutionId, cid);
    }

    @Transactional
    public Map<String, Object> updateSurveyStatus(UserPrincipal actor, long institutionId, long surveyId, Map<String, Object> body) {
        long cid = access.community(actor);
        access.requireAdmin(actor, institutionId);
        String status = requireStr(body.get("status"), "status is required").toUpperCase(Locale.ROOT);
        List<Map<String, Object>> rows = jdbc.queryForList("""
                UPDATE manacommunity.education_surveys SET status = ?, updated_at = NOW()
                WHERE id = ? AND institution_id = ? AND community_id = ?
                RETURNING id, title, status, updated_at
                """, status, surveyId, institutionId, cid);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Survey not found");
        return rows.get(0);
    }

    @Transactional
    public Map<String, Object> submitSurveyResponse(UserPrincipal actor, long institutionId, long surveyId, Map<String, Object> body) {
        long cid = access.community(actor);
        long uid = access.user(actor);
        moduleGate.requireModule(institutionId, cid, "SURVEYS");
        String answers = toJson(body.getOrDefault("answers", Map.of()), "{}");
        Integer rating = body.get("rating") instanceof Number n ? n.intValue() : null;
        String role = strOr(body.get("respondentRole"), "PARENT").toUpperCase(Locale.ROOT);
        return jdbc.queryForMap("""
                INSERT INTO manacommunity.education_survey_responses
                    (institution_id, community_id, survey_id, respondent_user_id, respondent_role, answers_json, rating, comments)
                VALUES (?, ?, ?, ?, ?, ?::jsonb, ?, ?)
                ON CONFLICT (survey_id, respondent_user_id) DO UPDATE SET
                    answers_json = EXCLUDED.answers_json,
                    rating = EXCLUDED.rating,
                    comments = EXCLUDED.comments,
                    submitted_at = NOW()
                RETURNING id, survey_id, respondent_role, rating, comments, submitted_at
                """, institutionId, cid, surveyId, uid, role, answers, rating, blankToNull(body.get("comments")));
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listSurveyResponses(UserPrincipal actor, long institutionId, long surveyId) {
        long cid = access.community(actor);
        access.requireAdmin(actor, institutionId);
        return jdbc.queryForList("""
                SELECT r.id, r.survey_id, r.respondent_role, r.rating, r.comments,
                       r.answers_json::text AS answers_json, r.submitted_at,
                       CASE WHEN s.anonymous THEN 'Anonymous' ELSE u.full_name END AS respondent_name
                FROM manacommunity.education_survey_responses r
                JOIN manacommunity.education_surveys s ON s.id = r.survey_id
                LEFT JOIN manacommunity.app_user u ON u.id = r.respondent_user_id
                WHERE r.survey_id = ? AND r.institution_id = ? AND r.community_id = ?
                ORDER BY r.submitted_at DESC LIMIT 300
                """, surveyId, institutionId, cid);
    }

    // ================================================================ Holistic Progress Cards

    @Transactional
    public Map<String, Object> createHolisticRubric(UserPrincipal actor, long institutionId, Map<String, Object> body) {
        long cid = access.community(actor);
        access.require(actor, institutionId, EducationPermission.EXAMS_MANAGE);
        moduleGate.requireModule(institutionId, cid, "HOLISTIC_PROGRESS");
        String domain = strOr(body.get("domain"), "COGNITIVE").toUpperCase(Locale.ROOT);
        String code = requireStr(body.get("competencyCode"), "competencyCode is required").toUpperCase(Locale.ROOT);
        String title = requireStr(body.get("title"), "title is required");
        String scale = toJson(body.getOrDefault("scaleLevels", List.of("BEGINNER", "DEVELOPING", "PROFICIENT", "EXEMPLARY")), "[]");
        return jdbc.queryForMap("""
                INSERT INTO manacommunity.education_holistic_rubrics
                    (institution_id, community_id, domain, competency_code, title, description, scale_levels_json, created_by)
                VALUES (?, ?, ?, ?, ?, ?, ?::jsonb, ?)
                RETURNING id, domain, competency_code, title, description, scale_levels_json::text AS scale_levels_json, active
                """, institutionId, cid, domain, code, title, blankToNull(body.get("description")), scale, access.user(actor));
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listHolisticRubrics(UserPrincipal actor, long institutionId) {
        long cid = access.community(actor);
        moduleGate.requireModule(institutionId, cid, "HOLISTIC_PROGRESS");
        return jdbc.queryForList("""
                SELECT id, domain, competency_code, title, description,
                       scale_levels_json::text AS scale_levels_json, active, created_at
                FROM manacommunity.education_holistic_rubrics
                WHERE institution_id = ? AND community_id = ? AND active = TRUE
                ORDER BY domain, competency_code
                """, institutionId, cid);
    }

    @Transactional
    public Map<String, Object> recordHolisticAssessment(UserPrincipal actor, long institutionId, long studentId, Map<String, Object> body) {
        long cid = access.community(actor);
        access.require(actor, institutionId, EducationPermission.MARKS_ENTER);
        access.requireStudent(institutionId, cid, studentId);
        moduleGate.requireModule(institutionId, cid, "HOLISTIC_PROGRESS");
        long rubricId = requireLong(body.get("rubricId"), "rubricId is required");
        Long yearId = body.get("academicYearId") instanceof Number n ? n.longValue() : null;
        String term = strOr(body.get("termLabel"), "TERM_1");
        String assessorType = strOr(body.get("assessorType"), "TEACHER").toUpperCase(Locale.ROOT);
        String level = requireStr(body.get("proficiencyLevel"), "proficiencyLevel is required").toUpperCase(Locale.ROOT);
        Double score = body.get("scoreNumeric") instanceof Number n ? n.doubleValue() : null;
        return jdbc.queryForMap("""
                INSERT INTO manacommunity.education_holistic_assessments
                    (institution_id, community_id, student_id, rubric_id, academic_year_id, term_label,
                     assessor_type, proficiency_level, score_numeric, remarks, assessed_by)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                RETURNING id, student_id, rubric_id, term_label, assessor_type, proficiency_level, score_numeric, remarks, assessed_at
                """, institutionId, cid, studentId, rubricId, yearId, term, assessorType, level, score, blankToNull(body.get("remarks")), access.user(actor));
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> studentHolisticAssessments(UserPrincipal actor, long institutionId, long studentId) {
        long cid = access.community(actor);
        if (!access.has(actor, institutionId, EducationPermission.STUDENTS_VIEW)
                && !access.isGuardianOf(actor, institutionId, studentId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Not authorised to view holistic progress");
        }
        return jdbc.queryForList("""
                SELECT a.id, a.student_id, a.rubric_id, r.domain, r.competency_code, r.title AS rubric_title,
                       a.term_label, a.assessor_type, a.proficiency_level, a.score_numeric, a.remarks, a.assessed_at
                FROM manacommunity.education_holistic_assessments a
                JOIN manacommunity.education_holistic_rubrics r ON r.id = a.rubric_id
                WHERE a.institution_id = ? AND a.community_id = ? AND a.student_id = ?
                ORDER BY a.assessed_at DESC, a.id DESC
                """, institutionId, cid, studentId);
    }

    // ================================================================ Undo & Recovery Centre

    @Transactional
    public Map<String, Object> archiveToRecoveryBin(UserPrincipal actor, long institutionId, Map<String, Object> body) {
        long cid = access.community(actor);
        access.requireAdmin(actor, institutionId);
        moduleGate.requireModule(institutionId, cid, "RECOVERY_CENTRE");
        String entityType = requireStr(body.get("entityType"), "entityType is required").toUpperCase(Locale.ROOT);
        String entityId = requireStr(body.get("entityId"), "entityId is required");
        String label = requireStr(body.get("displayLabel"), "displayLabel is required");
        String snapshot = toJson(body.getOrDefault("snapshot", Map.of()), "{}");
        return jdbc.queryForMap("""
                INSERT INTO manacommunity.education_recovery_bin
                    (institution_id, community_id, entity_type, entity_id, display_label, reason, snapshot_json, deleted_by)
                VALUES (?, ?, ?, ?, ?, ?, ?::jsonb, ?)
                RETURNING id, entity_type, entity_id, display_label, reason, status, deleted_at
                """, institutionId, cid, entityType, entityId, label, blankToNull(body.get("reason")), snapshot, access.user(actor));
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listRecoveryBin(UserPrincipal actor, long institutionId, String status) {
        long cid = access.community(actor);
        access.requireAdmin(actor, institutionId);
        String st = (status == null || status.isBlank()) ? "ARCHIVED" : status.toUpperCase(Locale.ROOT);
        return jdbc.queryForList("""
                SELECT b.id, b.entity_type, b.entity_id, b.display_label, b.reason, b.status,
                       b.snapshot_json::text AS snapshot_json, b.deleted_at, b.restored_at,
                       du.full_name AS deleted_by_name, ru.full_name AS restored_by_name
                FROM manacommunity.education_recovery_bin b
                LEFT JOIN manacommunity.app_user du ON du.id = b.deleted_by
                LEFT JOIN manacommunity.app_user ru ON ru.id = b.restored_by
                WHERE b.institution_id = ? AND b.community_id = ? AND b.status = ?
                ORDER BY b.deleted_at DESC LIMIT 200
                """, institutionId, cid, st);
    }

    @Transactional
    public Map<String, Object> restoreFromRecoveryBin(UserPrincipal actor, long institutionId, long itemId) {
        long cid = access.community(actor);
        access.requireAdmin(actor, institutionId);
        List<Map<String, Object>> rows = jdbc.queryForList("""
                UPDATE manacommunity.education_recovery_bin
                SET status = 'RESTORED', restored_by = ?, restored_at = NOW()
                WHERE id = ? AND institution_id = ? AND community_id = ? AND status = 'ARCHIVED'
                RETURNING id, entity_type, entity_id, display_label, status, restored_at
                """, access.user(actor), itemId, institutionId, cid);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Archived record not found");
        return rows.get(0);
    }

    // ================================================================ Campus CCTV Bridge

    @Transactional
    public Map<String, Object> createCctvLink(UserPrincipal actor, long institutionId, Map<String, Object> body) {
        long cid = access.community(actor);
        access.requireAdmin(actor, institutionId);
        moduleGate.requireModule(institutionId, cid, "CCTV_BRIDGE");
        Long branchId = body.get("branchId") instanceof Number n ? n.longValue() : null;
        String cameraCode = requireStr(body.get("cameraCode"), "cameraCode is required");
        String zoneLabel = requireStr(body.get("zoneLabel"), "zoneLabel is required");
        String accessLevel = strOr(body.get("accessLevel"), "ADMIN_ONLY").toUpperCase(Locale.ROOT);
        return jdbc.queryForMap("""
                INSERT INTO manacommunity.education_cctv_links
                    (institution_id, community_id, branch_id, camera_code, zone_label, stream_path, access_level, created_by)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                RETURNING id, branch_id, camera_code, zone_label, stream_path, access_level, active, created_at
                """, institutionId, cid, branchId, cameraCode, zoneLabel, blankToNull(body.get("streamPath")), accessLevel, access.user(actor));
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listCctvLinks(UserPrincipal actor, long institutionId) {
        long cid = access.community(actor);
        access.requireAdmin(actor, institutionId);
        return jdbc.queryForList("""
                SELECT id, branch_id, camera_code, zone_label, stream_path, access_level, active, created_at
                FROM manacommunity.education_cctv_links
                WHERE institution_id = ? AND community_id = ? AND active = TRUE
                ORDER BY zone_label, id
                """, institutionId, cid);
    }

    @Transactional
    public Map<String, Object> deleteCctvLink(UserPrincipal actor, long institutionId, long linkId) {
        long cid = access.community(actor);
        access.requireAdmin(actor, institutionId);
        int updated = jdbc.update("""
                UPDATE manacommunity.education_cctv_links SET active = FALSE
                WHERE id = ? AND institution_id = ? AND community_id = ?
                """, linkId, institutionId, cid);
        if (updated == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "CCTV link not found");
        return Map.of("id", linkId, "active", false);
    }

    // ---------------------------------------------------------------- helpers

    private Map<String, Object> enrichBranding(Map<String, Object> row) {
        Map<String, Object> out = new LinkedHashMap<>(row);
        out.put("facilities", parseJson(row.get("facilities_json"), List.of()));
        out.put("highlights", parseJson(row.get("highlights_json"), List.of()));
        out.put("social_links", parseJson(row.get("social_links_json"), Map.of()));
        return out;
    }

    private Object parseJson(Object raw, Object fallback) {
        if (raw == null || raw.toString().isBlank()) return fallback;
        try {
            return mapper.readValue(raw.toString(), Object.class);
        } catch (Exception ignored) {
            return fallback;
        }
    }

    private String toJson(Object value, String fallback) {
        if (value == null) return fallback;
        try {
            return mapper.writeValueAsString(value);
        } catch (Exception ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid JSON field");
        }
    }

    private static String blankToNull(Object value) {
        if (value == null) return null;
        String s = value.toString().trim();
        return s.isEmpty() ? null : s;
    }

    private static String strOr(Object value, String fallback) {
        String s = blankToNull(value);
        return s == null ? fallback : s;
    }

    private static String requireStr(Object value, String message) {
        String s = blankToNull(value);
        if (s == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
        return s;
    }

    private static long requireLong(Object value, String message) {
        if (value instanceof Number n) return n.longValue();
        try {
            return Long.parseLong(String.valueOf(value));
        } catch (Exception ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
        }
    }
}
