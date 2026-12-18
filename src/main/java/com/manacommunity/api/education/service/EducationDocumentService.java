package com.manacommunity.api.education.service;

import com.manacommunity.api.education.security.EducationPermission;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lowagie.text.Document;
import com.lowagie.text.DocumentException;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.manacommunity.api.education.service.EducationAccessSupport.*;

/**
 * Document templates, generated documents with tamper-evident signatures, public verification and expiry tracking.
 *
 * <p>Templates are plain text with {{placeholders}} from a fixed whitelist (plus {{extra.name}} values supplied at generation),
 * so nothing a user types is ever executed. A generated document stores the exact rendered text it was issued with.
 * A signature is an in-app acknowledgement by an authenticated signer: an HMAC over the document hash, signer and time.
 * It makes tampering detectable; it is not an Aadhaar eSign or a digital signature certificate.
 */
@Service
@RequiredArgsConstructor
public class EducationDocumentService {
    private static final String MODULE = "DOCUMENTS_PLUS";
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{\\s*([a-z]+(?:\\.[a-z_]{1,30})?)\\s*}}");
    private static final Set<String> COMMON_KEYS = Set.of("institution.name", "doc.number", "today");
    private static final Set<String> STUDENT_KEYS = Set.of("student.name", "student.admission_number", "student.dob", "student.gender", "student.class",
            "student.section", "student.academic_year", "student.admission_date", "guardian.name");
    private static final Set<String> STAFF_KEYS = Set.of("staff.name", "staff.role", "staff.joined_on");
    private static final Set<String> DOC_TYPES = Set.of("BONAFIDE", "TRANSFER_CERTIFICATE", "NOC", "CHARACTER", "FEE_CERTIFICATE", "STAFF_LETTER", "CUSTOM");
    private static final Pattern TOKEN = Pattern.compile("^[0-9a-f]{48}$");
    private static final SecureRandom RANDOM = new SecureRandom();

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final EducationAccessSupport access;
    private final EducationModuleGateService gate;
    private final EducationDashboardService dashboard;

    /** Same secret the audit trail uses; there is no default, so signing fails closed when it is missing. */
    @Value("${app.audit.hmac-secret:}")
    private String hmacSecret;

    private long scope(UserPrincipal actor, long institutionId) {
        long cid = access.community(actor);
        gate.requireModule(institutionId, cid, MODULE);
        return cid;
    }

    // ================================================================== templates

    @Transactional
    public Map<String, Object> saveTemplate(UserPrincipal actor, long institutionId, Map<String, Object> body) {
        long cid = scope(actor, institutionId);
        access.require(actor, institutionId, EducationPermission.DOCUMENTS_ISSUE);
        String code = requiredText(body, "code", 40).toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9_]", "_");
        String type = upper(body, "docType", "CUSTOM");
        if (!DOC_TYPES.contains(type)) throw bad("Invalid docType");
        String subject = upper(body, "subjectType", "STUDENT");
        if (!Set.of("STUDENT", "STAFF").contains(subject)) throw bad("subjectType must be STUDENT or STAFF");
        String text = requiredText(body, "body", 8000);
        if (text.length() < 20) throw bad("The template body is too short");
        validatePlaceholders(text, subject);
        Long validity = optionalLong(body, "validityDays");
        if (validity != null && (validity <= 0 || validity > 3650)) throw bad("validityDays must be between 1 and 3650");
        boolean requiresSignature = !Boolean.FALSE.equals(body.get("requiresSignature"));
        String signerRole = upper(body, "signerRole", "PRINCIPAL");
        List<Map<String, Object>> existing = jdbc.queryForList("SELECT id FROM manacommunity.education_document_templates WHERE institution_id=? AND community_id=? AND code=?", institutionId, cid, code);
        if (existing.isEmpty()) {
            Long id = jdbc.queryForObject("INSERT INTO manacommunity.education_document_templates(institution_id,community_id,code,title,doc_type,subject_type,body,requires_signature,signer_role,validity_days,created_by) VALUES (?,?,?,?,?,?,?,?,?,?,?) RETURNING id",
                    Long.class, institutionId, cid, code, requiredText(body, "title", 160), type, subject, text, requiresSignature, signerRole, validity == null ? null : validity.intValue(), access.user(actor));
            return template(id, cid);
        }
        long id = ((Number) existing.get(0).get("id")).longValue();
        jdbc.update("UPDATE manacommunity.education_document_templates SET title=?,doc_type=?,subject_type=?,body=?,requires_signature=?,signer_role=?,validity_days=?,active=?,version=version+1,updated_at=NOW() WHERE id=? AND community_id=?",
                requiredText(body, "title", 160), type, subject, text, requiresSignature, signerRole, validity == null ? null : validity.intValue(), !Boolean.FALSE.equals(body.get("active")), id, cid);
        return template(id, cid);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> templates(UserPrincipal actor, long institutionId) {
        long cid = scope(actor, institutionId);
        access.require(actor, institutionId, EducationPermission.DOCUMENTS_TEMPLATES_READ);
        return jdbc.queryForList("SELECT * FROM manacommunity.education_document_templates WHERE institution_id=? AND community_id=? ORDER BY title", institutionId, cid);
    }

    /** Renders a template for a subject without saving anything. */
    @Transactional(readOnly = true)
    public Map<String, Object> preview(UserPrincipal actor, long institutionId, Map<String, Object> body) {
        long cid = scope(actor, institutionId);
        access.require(actor, institutionId, EducationPermission.DOCUMENTS_ISSUE);
        Map<String, Object> t = access.one("SELECT * FROM manacommunity.education_document_templates WHERE id=? AND institution_id=? AND community_id=?", requiredLong(body, "templateId"), institutionId, cid);
        Map<String, String> values = values(institutionId, cid, t, body, "(assigned on issue)");
        return Map.of("text", render(String.valueOf(t.get("body")), values), "placeholders", placeholdersIn(String.valueOf(t.get("body"))));
    }

    // ================================================================== generate / sign / revoke

    @Transactional
    public Map<String, Object> generate(UserPrincipal actor, long institutionId, Map<String, Object> body) {
        long cid = scope(actor, institutionId);
        access.require(actor, institutionId, EducationPermission.DOCUMENTS_ISSUE);
        Map<String, Object> t = access.one("SELECT * FROM manacommunity.education_document_templates WHERE id=? AND institution_id=? AND community_id=? AND active=TRUE", requiredLong(body, "templateId"), institutionId, cid);
        String subject = String.valueOf(t.get("subject_type"));
        Long studentId = "STUDENT".equals(subject) ? requiredLong(body, "studentId") : null;
        Long staffId = "STAFF".equals(subject) ? requiredLong(body, "staffUserId") : null;
        Map<String, Object> snapshot = new LinkedHashMap<>();
        if ("TRANSFER_CERTIFICATE".equals(t.get("doc_type"))) clearance(institutionId, cid, studentId, body, snapshot);

        long id = jdbc.queryForObject("SELECT nextval(pg_get_serial_sequence('manacommunity.education_generated_documents','id'))", Long.class);
        String number = "DOC-" + LocalDate.now().getYear() + "-" + String.format("%05d", id);
        Map<String, String> values = values(institutionId, cid, t, body, number);
        String rendered = render(String.valueOf(t.get("body")), values);
        snapshot.put("values", values);
        String hash = sha256(rendered + "|" + number + "|" + (studentId != null ? "S" + studentId : "U" + staffId) + "|v" + t.get("version"));
        boolean needsSignature = Boolean.TRUE.equals(t.get("requires_signature"));
        LocalDate issuedOn = needsSignature ? null : LocalDate.now();
        Integer validity = t.get("validity_days") == null ? null : ((Number) t.get("validity_days")).intValue();
        jdbc.update("INSERT INTO manacommunity.education_generated_documents(id,institution_id,community_id,template_id,template_version,doc_number,doc_type,title,subject_type,student_id,staff_user_id,rendered_text,data_snapshot,content_hash,verification_token,status,issued_on,expires_on,generated_by) "
                        + "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?::jsonb,?,?,?,?,?,?)",
                id, institutionId, cid, t.get("id"), t.get("version"), number, t.get("doc_type"), t.get("title"), subject, studentId, staffId, rendered, json(snapshot), hash, token(),
                needsSignature ? "PENDING_SIGNATURE" : "ISSUED", issuedOn == null ? null : Date.valueOf(issuedOn),
                issuedOn != null && validity != null ? Date.valueOf(issuedOn.plusDays(validity)) : null, access.user(actor));
        if (!needsSignature) notifyIssued(institutionId, cid, id);
        return detail(id, cid);
    }

    /** Principal (or the template's signer role) signs; a guardian may acknowledge an issued student document. */
    @Transactional
    public Map<String, Object> sign(UserPrincipal actor, long institutionId, long documentId) {
        long cid = scope(actor, institutionId);
        Map<String, Object> d = lock(institutionId, cid, documentId);
        Map<String, Object> t = access.one("SELECT signer_role, validity_days FROM manacommunity.education_document_templates WHERE id=? AND community_id=?", d.get("template_id"), cid);
        String status = String.valueOf(d.get("status"));
        if ("REVOKED".equals(status)) throw bad("A revoked document cannot be signed");
        long uid = access.user(actor);
        String role;
        boolean guardianAck = false;
        if (canSignAs(actor, institutionId, String.valueOf(t.get("signer_role")))) {
            if (!"PENDING_SIGNATURE".equals(status)) throw bad("This document is already issued");
            role = String.valueOf(t.get("signer_role"));
        } else if ("STUDENT".equals(d.get("subject_type")) && access.isGuardianOf(actor, institutionId, ((Number) d.get("student_id")).longValue())) {
            if (!"ISSUED".equals(status)) throw bad("A guardian can acknowledge a document only after it is issued");
            role = "GUARDIAN";
            guardianAck = true;
        } else {
            throw forbidden("You are not allowed to sign this document");
        }
        String name = jdbc.queryForObject("SELECT COALESCE(full_name,'User') FROM manacommunity.app_user WHERE id=?", String.class, uid);
        Timestamp at = new Timestamp(System.currentTimeMillis());
        try {
            jdbc.update("INSERT INTO manacommunity.education_document_signatures(institution_id,community_id,document_id,signer_user_id,signer_role,signer_name,signature_hash,signed_at) VALUES (?,?,?,?,?,?,?,?)",
                    institutionId, cid, documentId, uid, role, name, signatureHash(String.valueOf(d.get("content_hash")), documentId, uid, at), at);
        } catch (DuplicateKeyException dup) {
            throw bad("You have already signed this document");
        }
        if (!guardianAck) {
            LocalDate today = LocalDate.now();
            Integer validity = t.get("validity_days") == null ? null : ((Number) t.get("validity_days")).intValue();
            jdbc.update("UPDATE manacommunity.education_generated_documents SET status='ISSUED',issued_on=?,expires_on=? WHERE id=? AND community_id=?",
                    Date.valueOf(today), validity == null ? null : Date.valueOf(today.plusDays(validity)), documentId, cid);
            notifyIssued(institutionId, cid, documentId);
        }
        return detail(documentId, cid);
    }

    @Transactional
    public Map<String, Object> revoke(UserPrincipal actor, long institutionId, long documentId, Map<String, Object> body) {
        long cid = scope(actor, institutionId);
        access.require(actor, institutionId, EducationPermission.DOCUMENTS_ISSUE);
        Map<String, Object> d = lock(institutionId, cid, documentId);
        if ("REVOKED".equals(d.get("status"))) throw bad("This document is already revoked");
        jdbc.update("UPDATE manacommunity.education_generated_documents SET status='REVOKED',revoked_by=?,revoked_at=NOW(),revoke_reason=? WHERE id=? AND community_id=?",
                access.user(actor), requiredText(body, "reason", 300), documentId, cid);
        return detail(documentId, cid);
    }

    // ================================================================== read

    @Transactional(readOnly = true)
    public List<Map<String, Object>> list(UserPrincipal actor, long institutionId, Long studentId, String status) {
        long cid = scope(actor, institutionId);
        StringBuilder sql = new StringBuilder("SELECT d.id, d.doc_number, d.doc_type, d.title, d.subject_type, d.student_id, d.staff_user_id, d.status, d.issued_on, d.expires_on, d.created_at, "
                + "s.admission_number, s.given_name, s.family_name, (SELECT COUNT(*) FROM manacommunity.education_document_signatures g WHERE g.document_id=d.id) AS signatures "
                + "FROM manacommunity.education_generated_documents d LEFT JOIN manacommunity.education_students s ON s.id=d.student_id AND s.institution_id=d.institution_id AND s.community_id=d.community_id "
                + "WHERE d.institution_id=? AND d.community_id=?");
        List<Object> args = new ArrayList<>(List.of(institutionId, cid));
        if (!access.has(actor, institutionId, EducationPermission.DOCUMENTS_ISSUE)) {
            sql.append(" AND d.status='ISSUED' AND (d.staff_user_id=? OR EXISTS (SELECT 1 FROM manacommunity.education_student_guardians gd WHERE gd.student_id=d.student_id AND gd.institution_id=d.institution_id AND gd.community_id=d.community_id AND gd.guardian_user_id=? AND gd.status='ACTIVE' AND gd.portal_access=TRUE))");
            args.add(access.user(actor));
            args.add(access.user(actor));
        }
        if (studentId != null) {
            sql.append(" AND d.student_id=?");
            args.add(studentId);
        }
        if (status != null && !status.isBlank()) {
            sql.append(" AND d.status=?");
            args.add(status.toUpperCase(Locale.ROOT));
        }
        sql.append(" ORDER BY d.created_at DESC LIMIT 300");
        return jdbc.queryForList(sql.toString(), args.toArray());
    }

    @Transactional(readOnly = true)
    public Map<String, Object> get(UserPrincipal actor, long institutionId, long documentId) {
        long cid = scope(actor, institutionId);
        Map<String, Object> d = detail(documentId, cid);
        requireVisible(actor, institutionId, d);
        return d;
    }

    @Transactional(readOnly = true)
    public byte[] pdf(UserPrincipal actor, long institutionId, long documentId) {
        long cid = scope(actor, institutionId);
        Map<String, Object> d = detail(documentId, cid);
        requireVisible(actor, institutionId, d);
        String institution = jdbc.queryForObject("SELECT name FROM manacommunity.education_institutions WHERE id=? AND community_id=?", String.class, institutionId, cid);
        return renderPdf(institution, d);
    }

    /** Admin check: recompute the content hash and every signature HMAC from stored data. */
    @Transactional(readOnly = true)
    public Map<String, Object> integrity(UserPrincipal actor, long institutionId, long documentId) {
        long cid = scope(actor, institutionId);
        access.require(actor, institutionId, EducationPermission.DOCUMENTS_ISSUE);
        Map<String, Object> d = detail(documentId, cid);
        @SuppressWarnings("unchecked") List<Map<String, Object>> sigs = (List<Map<String, Object>>) d.get("signature_list");
        String subjectKey = d.get("student_id") != null ? "S" + d.get("student_id") : "U" + d.get("staff_user_id");
        boolean contentOk = sha256(d.get("rendered_text") + "|" + d.get("doc_number") + "|" + subjectKey + "|v" + d.get("template_version")).equals(String.valueOf(d.get("content_hash")).trim());
        List<Map<String, Object>> checks = new ArrayList<>();
        for (Map<String, Object> s : sigs) {
            Timestamp at = (Timestamp) s.get("signed_at");
            boolean ok = signatureHash(String.valueOf(d.get("content_hash")).trim(), documentId, ((Number) s.get("signer_user_id")).longValue(), at).equals(String.valueOf(s.get("signature_hash")).trim());
            checks.add(Map.of("signer", s.get("signer_name"), "role", s.get("signer_role"), "valid", ok));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("contentIntact", contentOk);
        out.put("signatures", checks);
        out.put("allValid", contentOk && checks.stream().allMatch(c -> Boolean.TRUE.equals(c.get("valid"))));
        return out;
    }

    /** Public verification by token: minimal fields only; the holder is shown as first name and last initial. */
    @Transactional(readOnly = true)
    public Map<String, Object> verifyPublic(String token) {
        if (token == null || !TOKEN.matcher(token).matches()) throw notFound("Document not found");
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM manacommunity.education_verify_document(?)", token);
        if (rows.isEmpty()) throw notFound("Document not found");
        Map<String, Object> r = rows.get(0);
        Map<String, Object> out = new LinkedHashMap<>();
        boolean valid = "ISSUED".equals(r.get("status")) && (r.get("expires_on") == null || !((Date) r.get("expires_on")).toLocalDate().isBefore(LocalDate.now()));
        out.put("valid", valid);
        out.put("status", r.get("status"));
        out.put("docNumber", r.get("doc_number"));
        out.put("title", r.get("title"));
        out.put("institution", r.get("institution_name"));
        out.put("holder", r.get("holder_name"));
        out.put("issuedOn", r.get("issued_on") == null ? null : r.get("issued_on").toString());
        out.put("expiresOn", r.get("expires_on") == null ? null : r.get("expires_on").toString());
        out.put("signatures", r.get("signatures"));
        return out;
    }

    // ================================================================== expiry

    @Transactional
    public Map<String, Object> setStudentDocumentExpiry(UserPrincipal actor, long institutionId, long documentId, Map<String, Object> body) {
        long cid = scope(actor, institutionId);
        access.require(actor, institutionId, EducationPermission.DOCUMENTS_ISSUE);
        LocalDate on = optionalDate(body, "expiresOn");
        int n = jdbc.update("UPDATE manacommunity.education_student_documents SET expires_on=?,expiry_notified_at=NULL WHERE id=? AND institution_id=? AND community_id=?", on == null ? null : Date.valueOf(on), documentId, institutionId, cid);
        if (n == 0) throw notFound("Student document not found");
        return access.one("SELECT id, student_id, document_type, display_name, expires_on FROM manacommunity.education_student_documents WHERE id=? AND community_id=?", documentId, cid);
    }

    /** Documents (issued or uploaded) expiring within the window or already expired, soonest first. */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> expiring(UserPrincipal actor, long institutionId, int withinDays) {
        long cid = scope(actor, institutionId);
        access.require(actor, institutionId, EducationPermission.DOCUMENTS_ISSUE);
        int days = Math.max(0, Math.min(365, withinDays));
        return jdbc.queryForList(
                "SELECT * FROM (SELECT 'ISSUED' AS source, d.id, d.title, d.doc_number AS reference, s.admission_number, s.given_name, s.family_name, d.expires_on FROM manacommunity.education_generated_documents d "
                        + "LEFT JOIN manacommunity.education_students s ON s.id=d.student_id AND s.institution_id=d.institution_id AND s.community_id=d.community_id "
                        + "WHERE d.institution_id=? AND d.community_id=? AND d.status='ISSUED' AND d.expires_on IS NOT NULL "
                        + "UNION ALL SELECT 'UPLOADED', u.id, u.display_name, u.document_type, s.admission_number, s.given_name, s.family_name, u.expires_on FROM manacommunity.education_student_documents u "
                        + "JOIN manacommunity.education_students s ON s.id=u.student_id AND s.institution_id=u.institution_id AND s.community_id=u.community_id "
                        + "WHERE u.institution_id=? AND u.community_id=? AND u.expires_on IS NOT NULL) x "
                        + "WHERE expires_on <= CURRENT_DATE + ? ORDER BY expires_on LIMIT 300",
                institutionId, cid, institutionId, cid, days);
    }

    /** Scheduler entry point (per tenant): tell administrators once about documents expiring within 30 days. */
    @Transactional
    public int notifyExpiring(long institutionId, long cid) {
        List<Map<String, Object>> due = jdbc.queryForList(
                "SELECT 'ISSUED' AS source, id, title, expires_on FROM manacommunity.education_generated_documents WHERE institution_id=? AND community_id=? AND status='ISSUED' AND expires_on IS NOT NULL AND expires_on<=CURRENT_DATE+30 AND expiry_notified_at IS NULL "
                        + "UNION ALL SELECT 'UPLOADED', id, display_name, expires_on FROM manacommunity.education_student_documents WHERE institution_id=? AND community_id=? AND expires_on IS NOT NULL AND expires_on<=CURRENT_DATE+30 AND expiry_notified_at IS NULL",
                institutionId, cid, institutionId, cid);
        List<Long> admins = access.administratorIds(institutionId, cid);
        for (Map<String, Object> d : due) {
            boolean issued = "ISSUED".equals(d.get("source"));
            jdbc.update("UPDATE manacommunity.education_" + (issued ? "generated_documents" : "student_documents") + " SET expiry_notified_at=NOW() WHERE id=? AND community_id=?", d.get("id"), cid);
            for (Long adminId : admins) {
                access.notifyUser(institutionId, cid, adminId, "DOCUMENT_EXPIRING", "Document expiring", d.get("title") + " expires on " + d.get("expires_on"), issued ? "GENERATED_DOCUMENT" : "STUDENT_DOCUMENT", ((Number) d.get("id")).longValue());
            }
        }
        return due.size();
    }

    // ------------------------------------------------------------------ internals

    private void clearance(long institutionId, long cid, Long studentId, Map<String, Object> body, Map<String, Object> snapshot) {
        Long dues = jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_fee_invoices WHERE institution_id=? AND community_id=? AND student_id=? AND status IN ('ISSUED','PARTIAL') AND net_amount>paid_amount", Long.class, institutionId, cid, studentId);
        Long loans = jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_library_loans WHERE institution_id=? AND community_id=? AND student_id=? AND status='ISSUED'", Long.class, institutionId, cid, studentId);
        Long fines = jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_library_fines WHERE institution_id=? AND community_id=? AND student_id=? AND status='PENDING'", Long.class, institutionId, cid, studentId);
        List<String> blockers = new ArrayList<>();
        if (dues != null && dues > 0) blockers.add(dues + " unpaid fee invoice(s)");
        if (loans != null && loans > 0) blockers.add(loans + " library book(s) not returned");
        if (fines != null && fines > 0) blockers.add(fines + " pending library fine(s)");
        if (blockers.isEmpty()) return;
        if (!Boolean.TRUE.equals(body.get("overrideClearance"))) throw bad("Clearance pending: " + String.join(", ", blockers) + ". An administrator can override with a reason.");
        snapshot.put("clearanceOverride", Map.of("blockers", blockers, "reason", requiredText(body, "overrideReason", 300)));
    }

    private Map<String, String> values(long institutionId, long cid, Map<String, Object> t, Map<String, Object> body, String number) {
        Map<String, String> v = new LinkedHashMap<>();
        v.put("institution.name", jdbc.queryForObject("SELECT name FROM manacommunity.education_institutions WHERE id=? AND community_id=?", String.class, institutionId, cid));
        v.put("doc.number", number);
        v.put("today", LocalDate.now().toString());
        if ("STUDENT".equals(t.get("subject_type"))) {
            long studentId = requiredLong(body, "studentId");
            Map<String, Object> s = access.one("SELECT s.*, (SELECT e.section_id FROM manacommunity.education_student_enrollments e WHERE e.student_id=s.id AND e.community_id=s.community_id ORDER BY (e.status='ACTIVE') DESC, e.id DESC LIMIT 1) AS section_id, "
                    + "(SELECT e.academic_year_id FROM manacommunity.education_student_enrollments e WHERE e.student_id=s.id AND e.community_id=s.community_id ORDER BY (e.status='ACTIVE') DESC, e.id DESC LIMIT 1) AS year_id "
                    + "FROM manacommunity.education_students s WHERE s.id=? AND s.institution_id=? AND s.community_id=?", studentId, institutionId, cid);
            v.put("student.name", clean(((String) s.get("given_name")) + (s.get("family_name") == null ? "" : " " + s.get("family_name"))));
            v.put("student.admission_number", clean(String.valueOf(s.get("admission_number"))));
            v.put("student.dob", s.get("date_of_birth") == null ? "-" : s.get("date_of_birth").toString());
            v.put("student.gender", s.get("gender") == null ? "-" : clean(String.valueOf(s.get("gender"))));
            v.put("student.admission_date", s.get("admission_date") == null ? "-" : s.get("admission_date").toString());
            String cls = "-", sec = "-", year = "-";
            if (s.get("section_id") != null) {
                List<Map<String, Object>> r = jdbc.queryForList("SELECT c.name AS class_name, sec.name AS section_name FROM manacommunity.education_sections sec JOIN manacommunity.education_classes c ON c.id=sec.class_id WHERE sec.id=? AND sec.community_id=?", s.get("section_id"), cid);
                if (!r.isEmpty()) {
                    cls = clean(String.valueOf(r.get(0).get("class_name")));
                    sec = clean(String.valueOf(r.get(0).get("section_name")));
                }
            }
            if (s.get("year_id") != null) {
                List<String> y = jdbc.queryForList("SELECT name FROM manacommunity.education_academic_years WHERE id=? AND community_id=?", String.class, s.get("year_id"), cid);
                if (!y.isEmpty()) year = clean(y.get(0));
            }
            v.put("student.class", cls);
            v.put("student.section", sec);
            v.put("student.academic_year", year);
            List<String> guardian = jdbc.queryForList("SELECT COALESCE(u.full_name,'-') FROM manacommunity.education_student_guardians g JOIN manacommunity.app_user u ON u.id=g.guardian_user_id "
                    + "WHERE g.student_id=? AND g.institution_id=? AND g.community_id=? AND g.status='ACTIVE' ORDER BY g.is_primary_contact DESC NULLS LAST, g.id LIMIT 1", String.class, studentId, institutionId, cid);
            v.put("guardian.name", guardian.isEmpty() ? "-" : clean(guardian.get(0)));
        } else {
            long staffId = requiredLong(body, "staffUserId");
            List<Map<String, Object>> m = jdbc.queryForList("SELECT u.full_name, mem.role, mem.created_at FROM manacommunity.education_institution_members mem JOIN manacommunity.app_user u ON u.id=mem.user_id "
                    + "WHERE mem.institution_id=? AND mem.community_id=? AND mem.user_id=? AND mem.status='ACTIVE'", institutionId, cid, staffId);
            if (m.isEmpty()) throw bad("staffUserId must be an active member of this institution");
            v.put("staff.name", clean(String.valueOf(m.get(0).get("full_name"))));
            v.put("staff.role", clean(String.valueOf(m.get(0).get("role"))));
            v.put("staff.joined_on", m.get(0).get("created_at").toString().substring(0, 10));
        }
        if (body.get("extra") instanceof Map<?, ?> extra) {
            extra.forEach((k, val) -> v.put("extra." + String.valueOf(k).toLowerCase(Locale.ROOT), clean(String.valueOf(val))));
        }
        return v;
    }

    private static String render(String body, Map<String, String> values) {
        Matcher m = PLACEHOLDER.matcher(body);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String key = m.group(1);
            String value = values.get(key);
            if (value == null) throw bad("A value is required for {{" + key + "}}" + (key.startsWith("extra.") ? "; send it under extra." + key.substring(6) : ""));
            m.appendReplacement(out, Matcher.quoteReplacement(value));
        }
        m.appendTail(out);
        return out.toString();
    }

    private static List<String> placeholdersIn(String body) {
        List<String> keys = new ArrayList<>();
        Matcher m = PLACEHOLDER.matcher(body);
        while (m.find()) if (!keys.contains(m.group(1))) keys.add(m.group(1));
        return keys;
    }

    private static void validatePlaceholders(String body, String subject) {
        Matcher stray = Pattern.compile("\\{\\{(?!\\s*[a-z]+(?:\\.[a-z_]{1,30})?\\s*}})").matcher(body);
        if (stray.find()) throw bad("Unrecognised placeholder syntax (use {{student.name}}) near '" + body.substring(stray.start(), Math.min(body.length(), stray.start() + 20)) + "'");
        for (String key : placeholdersIn(body)) {
            boolean ok = COMMON_KEYS.contains(key) || key.startsWith("extra.") || ("STUDENT".equals(subject) ? STUDENT_KEYS : STAFF_KEYS).contains(key);
            if (!ok) throw bad("Placeholder {{" + key + "}} is not available for a " + subject.toLowerCase(Locale.ROOT) + " template");
        }
    }

    private static String clean(String s) {
        String t = s == null ? "" : s.replaceAll("[\\p{Cntrl}&&[^\\n]]", " ").trim();
        return t.length() > 200 ? t.substring(0, 200) : t;
    }

    private boolean canSignAs(UserPrincipal actor, long institutionId, String signerRole) {
        if (access.superAdmin(actor)) return true;
        String role = access.roleOrNull(actor, institutionId);
        if (role == null) return false;
        if ("PRINCIPAL".equals(signerRole)) return access.has(actor, institutionId, EducationPermission.DOCUMENTS_SIGN);
        return signerRole.equals(role) || "OWNER".equals(role);
    }

    private void requireVisible(UserPrincipal actor, long institutionId, Map<String, Object> d) {
        if (access.has(actor, institutionId, EducationPermission.DOCUMENTS_ISSUE)) return;
        if (!"ISSUED".equals(d.get("status"))) throw forbidden("This document is not available");
        if (d.get("staff_user_id") != null && ((Number) d.get("staff_user_id")).longValue() == access.user(actor)) return;
        if (d.get("student_id") != null && access.isGuardianOf(actor, institutionId, ((Number) d.get("student_id")).longValue())) return;
        throw forbidden("You cannot view this document");
    }

    private Map<String, Object> lock(long institutionId, long cid, long documentId) {
        return access.one("SELECT * FROM manacommunity.education_generated_documents WHERE id=? AND institution_id=? AND community_id=? FOR UPDATE", documentId, institutionId, cid);
    }

    private Map<String, Object> template(long id, long cid) {
        return access.one("SELECT * FROM manacommunity.education_document_templates WHERE id=? AND community_id=?", id, cid);
    }

    private Map<String, Object> detail(long id, long cid) {
        Map<String, Object> d = new LinkedHashMap<>(access.one("SELECT * FROM manacommunity.education_generated_documents WHERE id=? AND community_id=?", id, cid));
        d.put("signature_list", jdbc.queryForList("SELECT signer_user_id, signer_role, signer_name, signature_hash, signed_at FROM manacommunity.education_document_signatures WHERE document_id=? AND community_id=? ORDER BY signed_at", id, cid));
        return d;
    }

    private void notifyIssued(long institutionId, long cid, long documentId) {
        Map<String, Object> d = access.one("SELECT student_id, staff_user_id, title, doc_number FROM manacommunity.education_generated_documents WHERE id=? AND community_id=?", documentId, cid);
        if (d.get("student_id") != null) {
            dashboard.notifyParents(institutionId, cid, ((Number) d.get("student_id")).longValue(), "DOCUMENT_ISSUED", "Document issued", truncate(d.get("title") + " (" + d.get("doc_number") + ") is ready.", 400), "GENERATED_DOCUMENT", documentId);
        } else if (d.get("staff_user_id") != null) {
            access.notifyUser(institutionId, cid, ((Number) d.get("staff_user_id")).longValue(), "DOCUMENT_ISSUED", "Document issued", truncate(d.get("title") + " (" + d.get("doc_number") + ") is ready.", 400), "GENERATED_DOCUMENT", documentId);
        }
    }

    private String signatureHash(String contentHash, long documentId, long signerId, Timestamp at) {
        if (hmacSecret == null || hmacSecret.isBlank()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Document signing is not configured on this server");
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(hmacSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal((contentHash + "|" + documentId + "|" + signerId + "|" + at.getTime()).getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("Could not compute signature", e);
        }
    }

    private static String sha256(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String token() {
        byte[] b = new byte[24];
        RANDOM.nextBytes(b);
        return HexFormat.of().formatHex(b);
    }

    private String json(Object o) {
        try {
            return mapper.writeValueAsString(o);
        } catch (JsonProcessingException e) {
            throw bad("Could not serialise the document data");
        }
    }

    @SuppressWarnings("unchecked")
    private static byte[] renderPdf(String institution, Map<String, Object> d) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Document doc = new Document(PageSize.A4, 56, 56, 64, 56);
            com.lowagie.text.pdf.PdfWriter.getInstance(doc, out);
            doc.open();
            Font h1 = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 16);
            Font h2 = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 13);
            Font body = FontFactory.getFont(FontFactory.HELVETICA, 11);
            Font small = FontFactory.getFont(FontFactory.HELVETICA, 8);
            Font banner = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 12, java.awt.Color.RED);
            Paragraph inst = new Paragraph(institution, h1);
            inst.setAlignment(Element.ALIGN_CENTER);
            doc.add(inst);
            Paragraph title = new Paragraph(String.valueOf(d.get("title")), h2);
            title.setAlignment(Element.ALIGN_CENTER);
            title.setSpacingBefore(10);
            doc.add(title);
            String status = String.valueOf(d.get("status"));
            if (!"ISSUED".equals(status)) {
                Paragraph b = new Paragraph("PENDING_SIGNATURE".equals(status) ? "DRAFT - NOT YET ISSUED" : "REVOKED - NOT VALID", banner);
                b.setAlignment(Element.ALIGN_CENTER);
                b.setSpacingBefore(6);
                doc.add(b);
            }
            Paragraph meta = new Paragraph("No: " + d.get("doc_number") + "     Date: " + (d.get("issued_on") == null ? "-" : d.get("issued_on")) + (d.get("expires_on") == null ? "" : "     Valid until: " + d.get("expires_on")), small);
            meta.setSpacingBefore(10);
            meta.setSpacingAfter(14);
            doc.add(meta);
            for (String line : String.valueOf(d.get("rendered_text")).split("\n", -1)) {
                Paragraph p = new Paragraph(line.isBlank() ? " " : line, body);
                p.setLeading(16);
                doc.add(p);
            }
            Paragraph sigHead = new Paragraph("Signatures", h2);
            sigHead.setSpacingBefore(28);
            doc.add(sigHead);
            List<Map<String, Object>> sigs = (List<Map<String, Object>>) d.get("signature_list");
            for (Map<String, Object> s : sigs) {
                doc.add(new Paragraph("Digitally acknowledged by " + s.get("signer_name") + " (" + s.get("signer_role") + ") on " + String.valueOf(s.get("signed_at")).substring(0, 16)
                        + "   [" + String.valueOf(s.get("signature_hash")).trim().substring(0, 16) + "]", body));
            }
            if (sigs.isEmpty()) doc.add(new Paragraph("No signatures yet.", body));
            Paragraph verify = new Paragraph("Verify this document at /education/verify/" + String.valueOf(d.get("verification_token")).trim()
                    + "   Hash: " + String.valueOf(d.get("content_hash")).trim().substring(0, 24), small);
            verify.setSpacingBefore(24);
            doc.add(verify);
            doc.close();
            return out.toByteArray();
        } catch (DocumentException | java.io.IOException e) {
            throw new IllegalStateException("Could not render the PDF", e);
        }
    }
}
