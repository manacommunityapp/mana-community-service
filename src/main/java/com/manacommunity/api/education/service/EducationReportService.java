package com.manacommunity.api.education.service;

import com.lowagie.text.Document;
import com.lowagie.text.DocumentException;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import com.manacommunity.api.education.security.EducationPermission;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static com.manacommunity.api.education.service.EducationAccessSupport.*;

/**
 * Report centre: one registry of institution reports, each with filters, a JSON preview and Excel / PDF export.
 * Print is handled by the client from the preview. Every export is written to {@code education_data_export_logs}.
 */
@Service
@RequiredArgsConstructor
public class EducationReportService {
    private static final String MODULE = "REPORTS";
    private static final int PREVIEW_ROWS = 500;
    private static final int EXPORT_ROWS = 5000;

    public record Param(String key, String label, String type, boolean required) {}

    public record Col(String key, String label, boolean numeric) {}

    private record Def(String code, String title, String description, EducationPermission permission, List<Param> params, List<Col> columns) {}

    private static final List<Def> DEFS = List.of(
            new Def("STUDENT_STRENGTH", "Student strength by class and section", "Active enrolment against capacity for every section.", EducationPermission.DASHBOARD_VIEW,
                    List.of(new Param("academicYearId", "Academic year (defaults to active)", "number", false), new Param("branchId", "Branch", "number", false)),
                    List.of(col("branch", "Branch"), col("academic_year", "Academic year"), col("grade_level", "Grade"), col("class_name", "Class"),
                            col("section", "Section"), num("capacity", "Capacity"), num("enrolled", "Enrolled"), num("vacant", "Vacant"))),
            new Def("ATTENDANCE_MONTHLY", "Monthly attendance by student", "Period-wise attendance counts and percentage for one section and month.", EducationPermission.REPORTS_ACADEMIC,
                    List.of(new Param("sectionId", "Section", "number", true), new Param("month", "Month (YYYY-MM)", "month", true)),
                    List.of(col("admission_number", "Admission no."), col("student", "Student"), num("present", "Present"), num("late", "Late"),
                            num("absent", "Absent"), num("excused", "Excused"), num("marked", "Periods marked"), num("attendance_percent", "Attendance %"))),
            new Def("FEE_DUES", "Outstanding fee dues", "Students with unpaid or part-paid invoices, largest balance first.", EducationPermission.REPORTS_FINANCE,
                    List.of(new Param("academicYearId", "Academic year", "number", false), new Param("sectionId", "Section", "number", false)),
                    List.of(col("admission_number", "Admission no."), col("student", "Student"), col("grade_level", "Grade"), col("section", "Section"),
                            num("open_invoices", "Open invoices"), num("billed", "Billed"), num("paid", "Paid"), num("outstanding", "Outstanding"))),
            new Def("FEE_COLLECTION_BY_GRADE", "Fee collection by grade", "Billed, collected and outstanding amounts per grade.", EducationPermission.REPORTS_FINANCE,
                    List.of(new Param("academicYearId", "Academic year", "number", false)),
                    List.of(col("grade_level", "Grade"), num("invoices", "Invoices"), num("billed", "Billed"), num("collected", "Collected"),
                            num("outstanding", "Outstanding"), num("collection_percent", "Collection %"))),
            new Def("MARKS_RANKS", "Exam marks and ranks", "Scores, percentage, grade, result and class rank for one examination.", EducationPermission.REPORTS_ACADEMIC,
                    List.of(new Param("examId", "Examination", "number", true)),
                    List.of(num("rank", "Rank"), col("admission_number", "Admission no."), col("student", "Student"), num("score", "Score"),
                            num("maximum_score", "Out of"), num("percent", "Percent"), col("grade", "Grade"), col("result", "Result"))),
            new Def("DISCIPLINE_SUMMARY", "Discipline summary by student", "Incident counts by severity for a date range (defaults to the last 90 days).", EducationPermission.DISCIPLINE_MANAGE,
                    List.of(new Param("from", "From", "date", false), new Param("to", "To", "date", false)),
                    List.of(col("admission_number", "Admission no."), col("student", "Student"), num("incidents", "Incidents"), num("minor", "Minor"),
                            num("major", "Major"), num("critical", "Critical"), num("open_incidents", "Open"), col("last_incident", "Last incident"))),
            new Def("ATTENDANCE_CORRECTIONS", "Attendance correction log", "Correction requests with decision, for audit.", EducationPermission.ATTENDANCE_APPROVE,
                    List.of(new Param("from", "From", "date", false), new Param("to", "To", "date", false)),
                    List.of(col("attendance_date", "Attendance date"), col("admission_number", "Admission no."), col("student", "Student"),
                            col("current_status", "From"), col("requested_status", "To"), col("status", "Status"), col("requested_by", "Requested by"),
                            col("decided_by", "Decided by"), col("decision_note", "Decision note"))),
            new Def("CAMPUS_COMPARISON", "Campus comparison", "Students, today's attendance and fee collection side by side for each campus you can access.", EducationPermission.DASHBOARD_FINANCE,
                    List.of(),
                    List.of(col("branch", "Campus"), num("admitted", "Admitted"), num("applicants", "Applicants"), num("present_today", "Present today"), num("absent_today", "Absent today"),
                            num("fee_billed", "Fee billed"), num("fee_collected", "Fee collected"), num("fee_outstanding", "Outstanding"), num("collection_percent", "Collection %")))
    );

    private final JdbcTemplate jdbc;
    private final EducationAccessSupport access;
    private final EducationModuleGateService gate;

    // ------------------------------------------------------------------ catalog / run

    @Transactional(readOnly = true)
    public List<Map<String, Object>> catalog(UserPrincipal actor, long institutionId) {
        long cid = access.community(actor);
        gate.requireModule(institutionId, cid, MODULE);
        String role = effectiveRole(actor, institutionId);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Def d : DEFS) {
            if (!allowed(actor, institutionId, d)) continue;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("code", d.code());
            m.put("title", d.title());
            m.put("description", d.description());
            m.put("params", d.params());
            out.add(m);
        }
        return out;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> preview(UserPrincipal actor, long institutionId, String code, Map<String, String> filters) {
        return run(actor, institutionId, code, filters, PREVIEW_ROWS);
    }

    private Map<String, Object> run(UserPrincipal actor, long institutionId, String code, Map<String, String> filters, int limit) {
        long cid = access.community(actor);
        gate.requireModule(institutionId, cid, MODULE);
        Def def = def(code);
        String role = effectiveRole(actor, institutionId);
        if (!allowed(actor, institutionId, def)) throw forbidden("You do not have access to this report");
        for (Param p : def.params()) {
            if (p.required() && (filters.get(p.key()) == null || filters.get(p.key()).isBlank())) throw bad(p.label() + " is required");
        }
        if (sectionScoped(def) && !access.has(actor, institutionId, EducationPermission.ACADEMIC_VIEW_ALL)) authoriseTeacher(actor, institutionId, cid, def, filters);
        Map<String, String> effective = new java.util.LinkedHashMap<>(filters);
        effective.remove("_branchIds");
        if ("CAMPUS_COMPARISON".equals(def.code())) {
            // Campus scope comes from the caller's assignments, never from a request parameter.
            java.util.Set<Long> scope = access.permissions().branchScope(actor, institutionId);
            effective.put("_branchIds", scope.stream().map(String::valueOf).collect(java.util.stream.Collectors.joining(",")));
        }
        List<Map<String, Object>> rows = query(def, institutionId, cid, effective, limit + 1);
        boolean truncated = rows.size() > limit;
        if (truncated) rows = new ArrayList<>(rows.subList(0, limit));
        rows.forEach(r -> r.replaceAll((k, v) -> normalise(v)));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("code", def.code());
        out.put("title", def.title());
        out.put("generatedAt", LocalDateTime.now().toString());
        out.put("columns", def.columns());
        out.put("rows", rows);
        out.put("truncated", truncated);
        out.put("limit", limit);
        return out;
    }

    // ------------------------------------------------------------------ export

    public record Export(byte[] bytes, String filename, String contentType) {}

    @Transactional
    public Export export(UserPrincipal actor, long institutionId, String code, String format, Map<String, String> filters) {
        String fmt = format == null ? "xlsx" : format.toLowerCase(Locale.ROOT);
        if (!Set.of("xlsx", "pdf").contains(fmt)) throw bad("format must be xlsx or pdf");
        Map<String, Object> result = run(actor, institutionId, code, filters, EXPORT_ROWS);
        @SuppressWarnings("unchecked") List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("rows");
        @SuppressWarnings("unchecked") List<Col> cols = (List<Col>) result.get("columns");
        String title = String.valueOf(result.get("title"));
        String institution = jdbc.queryForObject("SELECT name FROM manacommunity.education_institutions WHERE id=? AND community_id=?", String.class, institutionId, access.community(actor));
        String subtitle = institution + " | " + describe(filters) + " | " + LocalDate.now();
        byte[] bytes = "pdf".equals(fmt) ? pdf(title, subtitle, cols, rows, Boolean.TRUE.equals(result.get("truncated")))
                : xlsx(title, subtitle, cols, rows);
        jdbc.update("INSERT INTO manacommunity.education_data_export_logs(institution_id,community_id,export_format,included_scopes,record_count,exported_by) VALUES (?,?,?,?,?,?)",
                institutionId, access.community(actor), fmt.toUpperCase(Locale.ROOT), "REPORT:" + code.toUpperCase(Locale.ROOT), rows.size(), access.user(actor));
        String file = code.toLowerCase(Locale.ROOT).replace('_', '-') + "-" + LocalDate.now() + "." + fmt;
        return new Export(bytes, file, "pdf".equals(fmt) ? "application/pdf" : "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
    }

    static byte[] xlsx(String title, String subtitle, List<Col> cols, List<Map<String, Object>> rows) {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = wb.createSheet(sheetName(title));
            org.apache.poi.ss.usermodel.Font bold = wb.createFont();
            bold.setBold(true);
            CellStyle head = wb.createCellStyle();
            head.setFont(bold);
            head.setFillForegroundColor(IndexedColors.LIGHT_CORNFLOWER_BLUE.getIndex());
            head.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            Row t = sheet.createRow(0);
            Cell tc = t.createCell(0);
            tc.setCellValue(title);
            CellStyle titleStyle = wb.createCellStyle();
            titleStyle.setFont(bold);
            tc.setCellStyle(titleStyle);
            sheet.createRow(1).createCell(0).setCellValue(subtitle);
            Row header = sheet.createRow(3);
            for (int i = 0; i < cols.size(); i++) {
                Cell c = header.createCell(i);
                c.setCellValue(cols.get(i).label());
                c.setCellStyle(head);
            }
            int r = 4;
            for (Map<String, Object> row : rows) {
                Row xr = sheet.createRow(r++);
                for (int i = 0; i < cols.size(); i++) {
                    Object v = row.get(cols.get(i).key());
                    Cell c = xr.createCell(i);
                    if (v instanceof Number n) c.setCellValue(n.doubleValue());
                    else c.setCellValue(v == null ? "" : spreadsheetSafe(String.valueOf(v)));
                }
            }
            for (int i = 0; i < cols.size(); i++) sheet.setColumnWidth(i, Math.min(40, Math.max(14, cols.get(i).label().length() + 4)) * 256);
            sheet.createFreezePane(0, 4);
            wb.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("Could not build Excel export", e);
        }
    }

    static byte[] pdf(String title, String subtitle, List<Col> cols, List<Map<String, Object>> rows, boolean truncated) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Document doc = new Document(PageSize.A4.rotate(), 24, 24, 28, 28);
            PdfWriter.getInstance(doc, out);
            doc.open();
            Font h1 = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 14);
            Font small = FontFactory.getFont(FontFactory.HELVETICA, 8);
            Font headFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 8);
            doc.add(new Paragraph(title, h1));
            Paragraph sub = new Paragraph(subtitle, small);
            sub.setSpacingAfter(8);
            doc.add(sub);
            PdfPTable table = new PdfPTable(Math.max(1, cols.size()));
            table.setWidthPercentage(100);
            table.setHeaderRows(1);
            for (Col c : cols) {
                PdfPCell cell = new PdfPCell(new Phrase(c.label(), headFont));
                cell.setBackgroundColor(new java.awt.Color(220, 230, 245));
                cell.setPadding(4);
                table.addCell(cell);
            }
            for (Map<String, Object> row : rows) {
                for (Col c : cols) {
                    Object v = row.get(c.key());
                    PdfPCell cell = new PdfPCell(new Phrase(v == null ? "" : String.valueOf(v), small));
                    cell.setPadding(3);
                    if (c.numeric()) cell.setHorizontalAlignment(Element.ALIGN_RIGHT);
                    table.addCell(cell);
                }
            }
            if (rows.isEmpty()) {
                PdfPCell empty = new PdfPCell(new Phrase("No records for the selected filters.", small));
                empty.setColspan(Math.max(1, cols.size()));
                empty.setPadding(6);
                table.addCell(empty);
            }
            doc.add(table);
            if (truncated) doc.add(new Paragraph("Output limited to the first " + rows.size() + " rows.", small));
            doc.add(new Paragraph("Generated by Mana Community Education ERP", small));
            doc.close();
            return out.toByteArray();
        } catch (DocumentException | IOException e) {
            throw new IllegalStateException("Could not build PDF export", e);
        }
    }

    // ------------------------------------------------------------------ queries

    private List<Map<String, Object>> query(Def def, long institutionId, long cid, Map<String, String> f, int limit) {
        List<Object> a = new ArrayList<>();
        a.add(institutionId);
        a.add(cid);
        switch (def.code()) {
            case "STUDENT_STRENGTH": {
                StringBuilder sql = new StringBuilder(
                        "SELECT b.name AS branch, y.name AS academic_year, c.grade_level, c.name AS class_name, s.name AS section, s.capacity, COUNT(e.id) AS enrolled, "
                                + "GREATEST(s.capacity - COUNT(e.id), 0) AS vacant "
                                + "FROM manacommunity.education_sections s "
                                + "JOIN manacommunity.education_classes c ON c.id=s.class_id AND c.institution_id=s.institution_id AND c.community_id=s.community_id "
                                + "JOIN manacommunity.education_branches b ON b.id=s.branch_id AND b.institution_id=s.institution_id AND b.community_id=s.community_id "
                                + "JOIN manacommunity.education_academic_years y ON y.id=s.academic_year_id AND y.institution_id=s.institution_id AND y.community_id=s.community_id "
                                + "LEFT JOIN manacommunity.education_student_enrollments e ON e.section_id=s.id AND e.institution_id=s.institution_id AND e.community_id=s.community_id AND e.status='ACTIVE' "
                                + "WHERE s.institution_id=? AND s.community_id=? AND s.active=TRUE");
                Long year = optLong(f, "academicYearId");
                if (year != null) {
                    sql.append(" AND s.academic_year_id=?");
                    a.add(year);
                } else {
                    sql.append(" AND y.status='ACTIVE'");
                }
                Long branch = optLong(f, "branchId");
                if (branch != null) {
                    sql.append(" AND s.branch_id=?");
                    a.add(branch);
                }
                sql.append(" GROUP BY b.name, y.name, c.grade_level, c.name, s.name, s.capacity ORDER BY b.name, c.grade_level, c.name, s.name LIMIT ").append(limit);
                return jdbc.queryForList(sql.toString(), a.toArray());
            }
            case "ATTENDANCE_MONTHLY": {
                YearMonth ym = parseMonth(f.get("month"));
                a.add(requiredId(f, "sectionId"));
                a.add(Date.valueOf(ym.atDay(1)));
                a.add(Date.valueOf(ym.plusMonths(1).atDay(1)));
                return jdbc.queryForList(
                        "SELECT st.admission_number, TRIM(st.given_name || ' ' || COALESCE(st.family_name,'')) AS student, "
                                + "COUNT(ar.id) FILTER (WHERE ar.status='PRESENT') AS present, COUNT(ar.id) FILTER (WHERE ar.status='LATE') AS late, "
                                + "COUNT(ar.id) FILTER (WHERE ar.status='ABSENT') AS absent, COUNT(ar.id) FILTER (WHERE ar.status='EXCUSED') AS excused, "
                                + "COUNT(ar.id) AS marked, "
                                + "ROUND(100.0 * COUNT(ar.id) FILTER (WHERE ar.status IN ('PRESENT','LATE')) / NULLIF(COUNT(ar.id),0), 1) AS attendance_percent "
                                + "FROM manacommunity.education_student_enrollments e "
                                + "JOIN manacommunity.education_students st ON st.id=e.student_id AND st.institution_id=e.institution_id AND st.community_id=e.community_id "
                                + "LEFT JOIN manacommunity.education_attendance_records ar ON ar.student_id=e.student_id AND ar.institution_id=e.institution_id AND ar.community_id=e.community_id "
                                + "AND ar.section_id=e.section_id AND ar.attendance_date>=? AND ar.attendance_date<? "
                                + "WHERE e.institution_id=? AND e.community_id=? AND e.section_id=? AND e.status='ACTIVE' "
                                + "GROUP BY st.id, st.admission_number, st.given_name, st.family_name ORDER BY st.admission_number LIMIT " + limit,
                        a.get(3), a.get(4), institutionId, cid, a.get(2));
            }
            case "FEE_DUES": {
                StringBuilder sql = new StringBuilder(
                        "SELECT st.admission_number, TRIM(st.given_name || ' ' || COALESCE(st.family_name,'')) AS student, c.grade_level, sec.name AS section, "
                                + "COUNT(fi.id) AS open_invoices, SUM(fi.net_amount) AS billed, SUM(fi.paid_amount) AS paid, SUM(fi.net_amount - fi.paid_amount) AS outstanding "
                                + "FROM manacommunity.education_fee_invoices fi "
                                + "JOIN manacommunity.education_students st ON st.id=fi.student_id AND st.institution_id=fi.institution_id AND st.community_id=fi.community_id "
                                + "LEFT JOIN manacommunity.education_student_enrollments e ON e.student_id=st.id AND e.academic_year_id=fi.academic_year_id AND e.institution_id=fi.institution_id AND e.community_id=fi.community_id AND e.status='ACTIVE' "
                                + "LEFT JOIN manacommunity.education_sections sec ON sec.id=e.section_id AND sec.institution_id=e.institution_id AND sec.community_id=e.community_id "
                                + "LEFT JOIN manacommunity.education_classes c ON c.id=sec.class_id AND c.institution_id=sec.institution_id AND c.community_id=sec.community_id "
                                + "WHERE fi.institution_id=? AND fi.community_id=? AND fi.status IN ('ISSUED','PARTIAL')");
                Long year = optLong(f, "academicYearId");
                if (year != null) {
                    sql.append(" AND fi.academic_year_id=?");
                    a.add(year);
                }
                Long section = optLong(f, "sectionId");
                if (section != null) {
                    sql.append(" AND e.section_id=?");
                    a.add(section);
                }
                sql.append(" GROUP BY st.id, st.admission_number, st.given_name, st.family_name, c.grade_level, sec.name "
                        + "HAVING SUM(fi.net_amount - fi.paid_amount) > 0 ORDER BY outstanding DESC LIMIT ").append(limit);
                return jdbc.queryForList(sql.toString(), a.toArray());
            }
            case "FEE_COLLECTION_BY_GRADE": {
                StringBuilder sql = new StringBuilder(
                        "SELECT COALESCE(c.grade_level,'Unassigned') AS grade_level, COUNT(fi.id) AS invoices, SUM(fi.net_amount) AS billed, SUM(fi.paid_amount) AS collected, "
                                + "SUM(CASE WHEN fi.status IN ('ISSUED','PARTIAL') THEN fi.net_amount - fi.paid_amount ELSE 0 END) AS outstanding, "
                                + "ROUND(100.0 * SUM(fi.paid_amount) / NULLIF(SUM(fi.net_amount),0), 1) AS collection_percent "
                                + "FROM manacommunity.education_fee_invoices fi "
                                + "LEFT JOIN manacommunity.education_student_enrollments e ON e.student_id=fi.student_id AND e.academic_year_id=fi.academic_year_id AND e.institution_id=fi.institution_id AND e.community_id=fi.community_id AND e.status='ACTIVE' "
                                + "LEFT JOIN manacommunity.education_sections sec ON sec.id=e.section_id AND sec.institution_id=e.institution_id AND sec.community_id=e.community_id "
                                + "LEFT JOIN manacommunity.education_classes c ON c.id=sec.class_id AND c.institution_id=sec.institution_id AND c.community_id=sec.community_id "
                                + "WHERE fi.institution_id=? AND fi.community_id=? AND fi.status<>'VOID'");
                Long year = optLong(f, "academicYearId");
                if (year != null) {
                    sql.append(" AND fi.academic_year_id=?");
                    a.add(year);
                }
                sql.append(" GROUP BY COALESCE(c.grade_level,'Unassigned') ORDER BY 1 LIMIT ").append(limit);
                return jdbc.queryForList(sql.toString(), a.toArray());
            }
            case "MARKS_RANKS": {
                return jdbc.queryForList(
                        "SELECT RANK() OVER (ORDER BY m.score DESC) AS rank, st.admission_number, TRIM(st.given_name || ' ' || COALESCE(st.family_name,'')) AS student, "
                                + "m.score, ex.maximum_score, ROUND(100.0 * m.score / ex.maximum_score, 1) AS percent, m.grade, "
                                + "CASE WHEN ex.passing_score IS NULL THEN '' WHEN m.score >= ex.passing_score THEN 'PASS' ELSE 'FAIL' END AS result "
                                + "FROM manacommunity.education_exam_marks m "
                                + "JOIN manacommunity.education_examinations ex ON ex.id=m.examination_id AND ex.institution_id=m.institution_id AND ex.community_id=m.community_id "
                                + "JOIN manacommunity.education_students st ON st.id=m.student_id AND st.institution_id=m.institution_id AND st.community_id=m.community_id "
                                + "WHERE m.institution_id=? AND m.community_id=? AND m.examination_id=? ORDER BY rank, st.admission_number LIMIT " + limit,
                        institutionId, cid, requiredId(f, "examId"));
            }
            case "DISCIPLINE_SUMMARY": {
                LocalDate to = optDate(f, "to", LocalDate.now());
                LocalDate from = optDate(f, "from", to.minusDays(90));
                return jdbc.queryForList(
                        "SELECT st.admission_number, TRIM(st.given_name || ' ' || COALESCE(st.family_name,'')) AS student, COUNT(i.id) AS incidents, "
                                + "COUNT(*) FILTER (WHERE i.severity='MINOR') AS minor, COUNT(*) FILTER (WHERE i.severity='MAJOR') AS major, "
                                + "COUNT(*) FILTER (WHERE i.severity='CRITICAL') AS critical, COUNT(*) FILTER (WHERE i.status<>'CLOSED') AS open_incidents, MAX(i.incident_date) AS last_incident "
                                + "FROM manacommunity.education_discipline_incidents i "
                                + "JOIN manacommunity.education_students st ON st.id=i.student_id AND st.institution_id=i.institution_id AND st.community_id=i.community_id "
                                + "WHERE i.institution_id=? AND i.community_id=? AND i.incident_date BETWEEN ? AND ? "
                                + "GROUP BY st.id, st.admission_number, st.given_name, st.family_name ORDER BY incidents DESC, st.admission_number LIMIT " + limit,
                        institutionId, cid, Date.valueOf(from), Date.valueOf(to));
            }
            case "ATTENDANCE_CORRECTIONS": {
                LocalDate to = optDate(f, "to", LocalDate.now());
                LocalDate from = optDate(f, "from", to.minusDays(90));
                return jdbc.queryForList(
                        "SELECT r.attendance_date, st.admission_number, TRIM(st.given_name || ' ' || COALESCE(st.family_name,'')) AS student, r.current_status, r.requested_status, "
                                + "r.status, ru.email AS requested_by, du.email AS decided_by, r.decision_note "
                                + "FROM manacommunity.education_attendance_correction_requests r "
                                + "JOIN manacommunity.education_students st ON st.id=r.student_id AND st.institution_id=r.institution_id AND st.community_id=r.community_id "
                                + "JOIN manacommunity.app_user ru ON ru.id=r.requested_by LEFT JOIN manacommunity.app_user du ON du.id=r.decided_by "
                                + "WHERE r.institution_id=? AND r.community_id=? AND r.attendance_date BETWEEN ? AND ? ORDER BY r.attendance_date DESC, r.id DESC LIMIT " + limit,
                        institutionId, cid, Date.valueOf(from), Date.valueOf(to));
            }
            case "CAMPUS_COMPARISON": {
                String scope = f.getOrDefault("_branchIds", "");
                String branchFilter = scope.matches("[0-9,]+") ? " AND b.id IN (" + scope + ")" : "";
                return jdbc.queryForList(
                        "SELECT x.*, ROUND(100.0 * x.fee_collected / NULLIF(x.fee_billed, 0), 1) AS collection_percent FROM ("
                                + "SELECT b.name AS branch, "
                                + "(SELECT COUNT(*) FROM manacommunity.education_students s WHERE s.branch_id=b.id AND s.institution_id=b.institution_id AND s.community_id=b.community_id AND s.status='ADMITTED') AS admitted, "
                                + "(SELECT COUNT(*) FROM manacommunity.education_students s WHERE s.branch_id=b.id AND s.institution_id=b.institution_id AND s.community_id=b.community_id AND s.status='APPLIED') AS applicants, "
                                + "(SELECT COUNT(*) FROM manacommunity.education_attendance_records ar JOIN manacommunity.education_sections sec ON sec.id=ar.section_id AND sec.institution_id=ar.institution_id AND sec.community_id=ar.community_id "
                                + "WHERE sec.branch_id=b.id AND ar.institution_id=b.institution_id AND ar.community_id=b.community_id AND ar.attendance_date=CURRENT_DATE AND ar.status IN ('PRESENT','LATE')) AS present_today, "
                                + "(SELECT COUNT(*) FROM manacommunity.education_attendance_records ar JOIN manacommunity.education_sections sec ON sec.id=ar.section_id AND sec.institution_id=ar.institution_id AND sec.community_id=ar.community_id "
                                + "WHERE sec.branch_id=b.id AND ar.institution_id=b.institution_id AND ar.community_id=b.community_id AND ar.attendance_date=CURRENT_DATE AND ar.status='ABSENT') AS absent_today, "
                                + "(SELECT COALESCE(SUM(fi.net_amount),0) FROM manacommunity.education_fee_invoices fi JOIN manacommunity.education_students s ON s.id=fi.student_id AND s.institution_id=fi.institution_id AND s.community_id=fi.community_id "
                                + "WHERE s.branch_id=b.id AND fi.institution_id=b.institution_id AND fi.community_id=b.community_id AND fi.status<>'VOID') AS fee_billed, "
                                + "(SELECT COALESCE(SUM(fi.paid_amount),0) FROM manacommunity.education_fee_invoices fi JOIN manacommunity.education_students s ON s.id=fi.student_id AND s.institution_id=fi.institution_id AND s.community_id=fi.community_id "
                                + "WHERE s.branch_id=b.id AND fi.institution_id=b.institution_id AND fi.community_id=b.community_id AND fi.status<>'VOID') AS fee_collected, "
                                + "(SELECT COALESCE(SUM(fi.net_amount - fi.paid_amount),0) FROM manacommunity.education_fee_invoices fi JOIN manacommunity.education_students s ON s.id=fi.student_id AND s.institution_id=fi.institution_id AND s.community_id=fi.community_id "
                                + "WHERE s.branch_id=b.id AND fi.institution_id=b.institution_id AND fi.community_id=b.community_id AND fi.status IN ('ISSUED','PARTIAL')) AS fee_outstanding "
                                + "FROM manacommunity.education_branches b WHERE b.institution_id=? AND b.community_id=?" + branchFilter + " ORDER BY b.name LIMIT " + limit + ") x",
                        institutionId, cid);
            }
            default:
                throw bad("Unknown report");
        }
    }

    // ------------------------------------------------------------------ access

    private String effectiveRole(UserPrincipal actor, long institutionId) {
        if (access.superAdmin(actor)) return "ADMIN";
        String role = access.roleOrNull(actor, institutionId);
        if (role == null) throw forbidden("Active institution membership is required");
        return role;
    }

    private boolean allowed(UserPrincipal actor, long institutionId, Def def) {
        return access.has(actor, institutionId, def.permission());
    }

    /** Attendance and marks reports are limited to the sections the person teaches unless they can see every section. */
    private static boolean sectionScoped(Def def) {
        return "ATTENDANCE_MONTHLY".equals(def.code()) || "MARKS_RANKS".equals(def.code());
    }

    /** Teachers may only run attendance / marks reports for sections they are allocated to or are class teacher of. */
    private void authoriseTeacher(UserPrincipal actor, long institutionId, long cid, Def def, Map<String, String> f) {
        long sectionId;
        if ("ATTENDANCE_MONTHLY".equals(def.code())) {
            sectionId = requiredId(f, "sectionId");
        } else {
            Map<String, Object> exam = access.one(
                    "SELECT section_id FROM manacommunity.education_examinations WHERE id=? AND institution_id=? AND community_id=?", requiredId(f, "examId"), institutionId, cid);
            sectionId = ((Number) exam.get("section_id")).longValue();
        }
        Integer n = jdbc.queryForObject(
                "SELECT (SELECT COUNT(*) FROM manacommunity.education_teacher_allocations WHERE institution_id=? AND community_id=? AND section_id=? AND teacher_user_id=? AND active=TRUE) "
                        + "+ (SELECT COUNT(*) FROM manacommunity.education_sections WHERE id=? AND institution_id=? AND community_id=? AND class_teacher_user_id=?)",
                Integer.class, institutionId, cid, sectionId, access.user(actor), sectionId, institutionId, cid, access.user(actor));
        if (n == null || n == 0) throw forbidden("Teacher is not assigned to this section");
    }

    // ------------------------------------------------------------------ helpers

    private static Def def(String code) {
        return DEFS.stream().filter(d -> d.code().equalsIgnoreCase(code)).findFirst().orElseThrow(() -> notFound("Unknown report: " + code));
    }

    private static Col col(String key, String label) {
        return new Col(key, label, false);
    }

    private static Col num(String key, String label) {
        return new Col(key, label, true);
    }

    private static Long optLong(Map<String, String> f, String key) {
        String v = f.get(key);
        if (v == null || v.isBlank()) return null;
        try {
            return Long.parseLong(v.trim());
        } catch (NumberFormatException e) {
            throw bad(key + " must be numeric");
        }
    }

    private static long requiredId(Map<String, String> f, String key) {
        Long v = optLong(f, key);
        if (v == null) throw bad(key + " is required");
        return v;
    }

    private static YearMonth parseMonth(String raw) {
        try {
            return YearMonth.parse(raw.trim());
        } catch (Exception e) {
            throw bad("month must be YYYY-MM");
        }
    }

    private static LocalDate optDate(Map<String, String> f, String key, LocalDate fallback) {
        String v = f.get(key);
        if (v == null || v.isBlank()) return fallback;
        try {
            return LocalDate.parse(v.trim());
        } catch (Exception e) {
            throw bad(key + " must be YYYY-MM-DD");
        }
    }

    private static Object normalise(Object v) {
        if (v instanceof Date d) return d.toLocalDate().toString();
        if (v instanceof Timestamp t) return t.toInstant().toString();
        return v;
    }

    private static String describe(Map<String, String> filters) {
        if (filters.isEmpty()) return "no filters";
        StringBuilder sb = new StringBuilder();
        filters.forEach((k, v) -> {
            if (v != null && !v.isBlank()) sb.append(sb.length() == 0 ? "" : ", ").append(k).append('=').append(v);
        });
        return sb.length() == 0 ? "no filters" : sb.toString();
    }

    private static String sheetName(String title) {
        String cleaned = title.replaceAll("[\\\\/?*\\[\\]:]", " ");
        return cleaned.length() > 31 ? cleaned.substring(0, 31) : cleaned;
    }

    /** Neutralise spreadsheet formula injection for text taken from user-entered data. */
    private static String spreadsheetSafe(String s) {
        return !s.isEmpty() && "=+-@".indexOf(s.charAt(0)) >= 0 ? "'" + s : s;
    }
}
