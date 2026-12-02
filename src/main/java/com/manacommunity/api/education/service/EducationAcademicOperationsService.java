package com.manacommunity.api.education.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.media.entity.MediaModule;
import com.manacommunity.api.media.repository.MediaRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.Date;
import java.sql.Time;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;

@Service
@RequiredArgsConstructor
public class EducationAcademicOperationsService {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final MediaRepository media;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private EducationReadCache readCache;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private EducationDashboardService dashboard;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private org.springframework.beans.factory.ObjectProvider<org.springframework.ai.chat.client.ChatClient> chatClients;
    private final SecureRandom secureRandom = new SecureRandom();

    @Transactional
    public Map<String,Object> createTimetable(UserPrincipal actor,long institutionId,Map<String,Object>b) {
        long cid=community(actor);long section=num(b,"sectionId"),year=num(b,"academicYearId"),branch=num(b,"branchId"),course=num(b,"courseId"),teacher=num(b,"teacherUserId");
        requireManageSection(actor,institutionId,section,year,course);
        if(!isAdmin(actor,institutionId)&&teacher!=user(actor))throw forbidden("Teachers may only schedule their own classes");
        one("SELECT id FROM manacommunity.education_sections WHERE id=? AND institution_id=? AND community_id=? AND branch_id=? AND academic_year_id=? AND active=true",section,institutionId,cid,branch,year);
        one("SELECT id FROM manacommunity.education_courses WHERE id=? AND institution_id=? AND community_id=? AND active=true",course,institutionId,cid);
        if(!isTeacher(institutionId,cid,teacher))throw bad("teacherUserId must have active TEACHER membership");
        requireTeacherAllocation(institutionId,cid,section,year,course,teacher);
        int day=integer(b,"dayOfWeek");if(day<1||day>7)throw bad("dayOfWeek uses ISO numbering: Monday=1 through Sunday=7");
        Time start=time(b,"startsAt"),end=time(b,"endsAt");if(!end.after(start))throw bad("endsAt must be after startsAt");
        Date from=date(b,"effectiveFrom"),until=optionalDate(b,"effectiveUntil");if(until!=null&&until.before(from))throw bad("effectiveUntil must not precede effectiveFrom");
        // Serialize schedule edits per institution so concurrent writes cannot create a clash.
        one("SELECT id FROM manacommunity.education_institutions WHERE id=? AND community_id=? FOR UPDATE",institutionId,cid);
        Integer conflict=jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_timetable_entries WHERE institution_id=? AND community_id=? AND active=true AND day_of_week=? AND starts_at<? AND ends_at>? AND effective_from<=COALESCE(?,DATE '9999-12-31') AND COALESCE(effective_until,DATE '9999-12-31')>=? AND (section_id=? OR teacher_user_id=?)",Integer.class,institutionId,cid,day,end,start,until,from,section,teacher);
        if(conflict!=null&&conflict>0)throw bad("Timetable overlaps an existing section or teacher slot");
        Long id=jdbc.queryForObject("INSERT INTO manacommunity.education_timetable_entries(institution_id,community_id,branch_id,section_id,academic_year_id,course_id,teacher_user_id,day_of_week,starts_at,ends_at,room,effective_from,effective_until,created_by) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?) RETURNING id",Long.class,institutionId,cid,branch,section,year,course,teacher,day,start,end,b.get("room"),from,until,user(actor));
        if(readCache!=null)readCache.evictTimetables();
        return one("SELECT * FROM manacommunity.education_timetable_entries WHERE id=? AND community_id=?",id,cid);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> timetable(UserPrincipal actor,long institutionId,long sectionId,Long yearId) {
        long cid=community(actor);requireReadSection(actor,institutionId,sectionId,yearId);
        if(readCache!=null)return readCache.loadTimetable(institutionId,cid,sectionId,yearId);
        String sql="SELECT t.*,s.name AS section_name,c.name AS course_name,u.full_name AS teacher_name FROM manacommunity.education_timetable_entries t JOIN manacommunity.education_sections s ON s.id=t.section_id AND s.community_id=t.community_id JOIN manacommunity.education_courses c ON c.id=t.course_id AND c.community_id=t.community_id JOIN manacommunity.app_user u ON u.id=t.teacher_user_id WHERE t.institution_id=? AND t.community_id=? AND t.section_id=? AND t.active=true";
        if(yearId!=null)return jdbc.queryForList(sql+" AND t.academic_year_id=? ORDER BY t.day_of_week,t.starts_at",institutionId,cid,sectionId,yearId);
        return jdbc.queryForList(sql+" ORDER BY t.academic_year_id DESC,t.day_of_week,t.starts_at",institutionId,cid,sectionId);
    }

    /** Returns a teacher's cross-section timetable and computed weekly workload minutes. */
    @Transactional(readOnly=true)
    public Map<String,Object> teacherTimetable(UserPrincipal actor,long institutionId,long teacherUserId,Long yearId) {
        long cid=community(actor);
        if(!superAdmin(actor)) {
            String role=memberRole(actor,institutionId);
            if("TEACHER".equals(role)&&teacherUserId!=user(actor)) {
                throw forbidden("Teachers may view only their own teaching schedule");
            }
        }
        StringBuilder sql=new StringBuilder("""
                SELECT t.*,s.name AS section_name,c.name AS course_name,c.code AS course_code,u.full_name AS teacher_name
                FROM manacommunity.education_timetable_entries t
                JOIN manacommunity.education_sections s ON s.id=t.section_id AND s.community_id=t.community_id
                JOIN manacommunity.education_courses c ON c.id=t.course_id AND c.community_id=t.community_id
                JOIN manacommunity.app_user u ON u.id=t.teacher_user_id
                WHERE t.institution_id=? AND t.community_id=? AND t.teacher_user_id=? AND t.active=true
                """);
        List<Object> params=new ArrayList<>(List.of(institutionId,cid,teacherUserId));
        if(yearId!=null){sql.append(" AND t.academic_year_id=?");params.add(yearId);}
        sql.append(" ORDER BY t.day_of_week,t.starts_at");
        List<Map<String,Object>> entries=jdbc.queryForList(sql.toString(),params.toArray());
        long weeklyMinutes=0;
        for(Map<String,Object> e:entries) {
            try {
                if(e.get("starts_at") instanceof Time st && e.get("ends_at") instanceof Time en) {
                    weeklyMinutes+=Math.max(0,Duration.between(st.toLocalTime(),en.toLocalTime()).toMinutes());
                }
            } catch(Exception ignored) {}
        }
        return Map.of(
                "teacherUserId",teacherUserId,
                "totalPeriods",entries.size(),
                "weeklyMinutes",weeklyMinutes,
                "weeklyHours",Math.round((weeklyMinutes/60.0)*10.0)/10.0,
                "entries",entries
        );
    }

    @Transactional
    public Map<String,Object> deactivateTimetable(UserPrincipal actor,long institutionId,long entryId) {
        long cid=community(actor);Map<String,Object>t=one("SELECT * FROM manacommunity.education_timetable_entries WHERE id=? AND institution_id=? AND community_id=? FOR UPDATE",entryId,institutionId,cid);requireManageSection(actor,institutionId,num(t,"section_id"),num(t,"academic_year_id"),num(t,"course_id"));
        jdbc.update("UPDATE manacommunity.education_timetable_entries SET active=false,updated_at=NOW() WHERE id=? AND community_id=?",entryId,cid);
        if(readCache!=null)readCache.evictTimetables();
        return one("SELECT * FROM manacommunity.education_timetable_entries WHERE id=? AND community_id=?",entryId,cid);
    }

    @Transactional
    public List<Map<String,Object>> recordClassAttendance(UserPrincipal actor,long institutionId,long entryId,Map<String,Object>b) {
        long cid=community(actor);Map<String,Object>t=one("SELECT * FROM manacommunity.education_timetable_entries WHERE id=? AND institution_id=? AND community_id=? AND active=true",entryId,institutionId,cid);long section=num(t,"section_id"),year=num(t,"academic_year_id"),course=num(t,"course_id");requireManageSection(actor,institutionId,section,year,course);
        Date attendanceDate=date(b,"attendanceDate");LocalDate day=attendanceDate.toLocalDate();if(day.isAfter(LocalDate.now()))throw bad("Attendance cannot be recorded for a future date");if(day.getDayOfWeek().getValue()!=num(t,"day_of_week"))throw bad("Attendance date does not match the timetable day");if(day.isBefore(((Date)t.get("effective_from")).toLocalDate())||(t.get("effective_until")!=null&&day.isAfter(((Date)t.get("effective_until")).toLocalDate())))throw bad("Timetable entry is not effective on this date");
        Object raw=b.get("records");if(!(raw instanceof List<?> records)||records.isEmpty())throw bad("records must contain at least one student attendance entry");List<Map<String,Object>> saved=new ArrayList<>();
        for(Object item:records){if(!(item instanceof Map<?,?> rawMap))throw bad("Each record must be an object");@SuppressWarnings("unchecked") Map<String,Object> rec=(Map<String,Object>)rawMap;long student=num(rec,"studentId");String status=required(rec,"status").toUpperCase(Locale.ROOT);if(!Set.of("PRESENT","ABSENT","LATE","EXCUSED").contains(status))throw bad("Invalid attendance status");Map<String,Object>enrollment=one("SELECT * FROM manacommunity.education_student_enrollments WHERE student_id=? AND institution_id=? AND community_id=? AND section_id=? AND academic_year_id=? AND status='ACTIVE' AND enrolled_on<=?",student,institutionId,cid,section,year,attendanceDate);
            List<Map<String,Object>> existing=jdbc.queryForList("SELECT id,status FROM manacommunity.education_attendance_records WHERE student_id=? AND institution_id=? AND community_id=? AND attendance_date=? AND timetable_entry_id=? LIMIT 1",student,institutionId,cid,attendanceDate,entryId);
            String prevStatus=null;
            String correctionReason=rec.get("correctionReason")!=null?rec.get("correctionReason").toString().trim():(rec.get("reason")!=null?rec.get("reason").toString().trim():"");
            if(!existing.isEmpty()){
                prevStatus=String.valueOf(existing.get(0).get("status"));
                if(day.isBefore(LocalDate.now())&&!isAdmin(actor,institutionId)){
                    throw forbidden("Past-date attendance corrections require ADMIN or PRINCIPAL role");
                }
                if(correctionReason.isBlank()){
                    throw bad("correctionReason is required to modify an existing class attendance record");
                }
            }
            Long id=jdbc.queryForObject("INSERT INTO manacommunity.education_attendance_records(institution_id,community_id,student_id,enrollment_id,section_id,academic_year_id,timetable_entry_id,attendance_date,status,note,recorded_by) VALUES (?,?,?,?,?,?,?,?,?,?,?) ON CONFLICT (student_id,attendance_date,timetable_entry_id) WHERE timetable_entry_id IS NOT NULL DO UPDATE SET enrollment_id=EXCLUDED.enrollment_id,status=EXCLUDED.status,note=EXCLUDED.note,recorded_by=EXCLUDED.recorded_by,recorded_at=NOW() RETURNING id",Long.class,institutionId,cid,student,enrollment.get("id"),section,year,entryId,attendanceDate,status,rec.get("note"),user(actor));
            if(prevStatus!=null){
                jdbc.update("INSERT INTO manacommunity.education_attendance_audit(institution_id,community_id,attendance_record_id,student_id,timetable_entry_id,attendance_date,previous_status,new_status,reason,corrected_by) VALUES (?,?,?,?,?,?,?,?,?,?)",
                        institutionId,cid,id,student,entryId,attendanceDate,prevStatus,status,correctionReason,user(actor));
            }
            saved.add(one("SELECT * FROM manacommunity.education_attendance_records WHERE id=? AND community_id=?",id,cid));}
        return saved;
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> classAttendance(UserPrincipal actor,long institutionId,long entryId,LocalDate date) {
        long cid=community(actor);Map<String,Object>t=one("SELECT * FROM manacommunity.education_timetable_entries WHERE id=? AND institution_id=? AND community_id=?",entryId,institutionId,cid);requireManageSection(actor,institutionId,num(t,"section_id"),num(t,"academic_year_id"),num(t,"course_id"));if(date.getDayOfWeek().getValue()!=num(t,"day_of_week"))throw bad("Date does not match the timetable day");
        return jdbc.queryForList("SELECT s.id AS student_id,s.student_code,s.given_name,s.family_name,a.status AS attendance_status,a.note,a.recorded_at FROM manacommunity.education_student_enrollments e JOIN manacommunity.education_students s ON s.id=e.student_id AND s.community_id=e.community_id LEFT JOIN manacommunity.education_attendance_records a ON a.student_id=e.student_id AND a.community_id=e.community_id AND a.timetable_entry_id=? AND a.attendance_date=? WHERE e.institution_id=? AND e.community_id=? AND e.section_id=? AND e.academic_year_id=? AND e.status='ACTIVE' ORDER BY s.family_name,s.given_name",entryId,Date.valueOf(date),institutionId,cid,num(t,"section_id"),num(t,"academic_year_id"));
    }

    @Transactional
    public Map<String,Object> createLearningTask(UserPrincipal actor,long institutionId,String type,Map<String,Object>b) {
        long cid=community(actor),section=num(b,"sectionId"),year=num(b,"academicYearId"),course=num(b,"courseId"),branch=num(b,"branchId");String kind=type.toUpperCase(Locale.ROOT);if(!Set.of("HOMEWORK","ASSIGNMENT").contains(kind))throw bad("Unsupported task type");requireManageSection(actor,institutionId,section,year,course);one("SELECT id FROM manacommunity.education_sections WHERE id=? AND institution_id=? AND community_id=? AND branch_id=? AND academic_year_id=?",section,institutionId,cid,branch,year);one("SELECT id FROM manacommunity.education_courses WHERE id=? AND institution_id=? AND community_id=?",course,institutionId,cid);
        Timestamp due=optionalTimestamp(b,"dueAt");String status=value(b,"status","PUBLISHED").toUpperCase(Locale.ROOT);if(!Set.of("DRAFT","PUBLISHED").contains(status))throw bad("Task status must be DRAFT or PUBLISHED");validateScale(institutionId,cid,b.get("gradingScaleName"));
        Long id=jdbc.queryForObject("INSERT INTO manacommunity.education_learning_tasks(institution_id,community_id,branch_id,section_id,academic_year_id,course_id,task_type,title,instructions,assigned_on,due_at,maximum_score,grading_scale_name,status,created_by) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?) RETURNING id",Long.class,institutionId,cid,branch,section,year,course,kind,required(b,"title"),required(b,"instructions"),optionalDate(b,"assignedOn")==null?Date.valueOf(LocalDate.now()):optionalDate(b,"assignedOn"),due,b.get("maximumScore"),b.get("gradingScaleName"),status,user(actor));return one("SELECT * FROM manacommunity.education_learning_tasks WHERE id=? AND community_id=?",id,cid);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> learningTasks(UserPrincipal actor,long institutionId,long sectionId,String type) {
        long cid=community(actor);requireReadSection(actor,institutionId,sectionId,null);String kind=type.toUpperCase(Locale.ROOT);if(!Set.of("HOMEWORK","ASSIGNMENT").contains(kind))throw bad("Unsupported task type");return jdbc.queryForList("SELECT t.*,c.name AS course_name FROM manacommunity.education_learning_tasks t JOIN manacommunity.education_courses c ON c.id=t.course_id AND c.community_id=t.community_id WHERE t.institution_id=? AND t.community_id=? AND t.section_id=? AND t.task_type=? AND t.status='PUBLISHED' ORDER BY t.due_at DESC,t.id DESC",institutionId,cid,sectionId,kind);
    }

    @Transactional
    public Map<String,Object> submitLearningTask(UserPrincipal actor,long institutionId,long taskId,long studentId,Map<String,Object>b) {
        long cid=community(actor);Map<String,Object>task=one("SELECT * FROM manacommunity.education_learning_tasks WHERE id=? AND institution_id=? AND community_id=? AND status='PUBLISHED'",taskId,institutionId,cid);if(!isGuardian(actor,studentId,cid))throw forbidden("An active guardian relationship is required to submit work for this student");one("SELECT id FROM manacommunity.education_student_enrollments WHERE student_id=? AND institution_id=? AND community_id=? AND section_id=? AND academic_year_id=? AND status='ACTIVE'",studentId,institutionId,cid,num(task,"section_id"),num(task,"academic_year_id"));
        // Published work remains submittable after its deadline and is marked late below.
        UUID mediaId=b.get("mediaId")==null?null:uuid(b.get("mediaId"));if(mediaId!=null){var file=media.findByExternalIdAndCommunityIdAndDeletedFalse(mediaId,cid).orElseThrow(()->bad("Submission file was not found"));String moduleId="task-"+taskId+"-student-"+studentId;if(file.getModule()!=MediaModule.EDUCATION||!moduleId.equals(file.getModuleId())||!Objects.equals(file.getUploadedBy(),user(actor)))throw bad("Submission file must be uploaded by you for this student and task");}
        if((b.get("answerText")==null||b.get("answerText").toString().isBlank())&&mediaId==null)throw bad("Provide answerText or mediaId");
        String status=task.get("due_at")!=null&&asInstant(task.get("due_at")).isBefore(Instant.now())?"LATE":"SUBMITTED";
        Long id=jdbc.queryForObject("INSERT INTO manacommunity.education_learning_submissions(institution_id,community_id,task_id,student_id,submitted_by,answer_text,media_id,status) VALUES (?,?,?,?,?,?,?,?) ON CONFLICT (task_id,student_id) DO UPDATE SET submitted_by=EXCLUDED.submitted_by,answer_text=EXCLUDED.answer_text,media_id=EXCLUDED.media_id,status=EXCLUDED.status,submitted_at=NOW(),score=NULL,grade=NULL,feedback=NULL,graded_by=NULL,graded_at=NULL RETURNING id",Long.class,institutionId,cid,taskId,studentId,user(actor),b.get("answerText"),mediaId,status);return one("SELECT id,task_id,student_id,status,submitted_at FROM manacommunity.education_learning_submissions WHERE id=? AND community_id=?",id,cid);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> submissions(UserPrincipal actor,long institutionId,long taskId) {
        long cid=community(actor);Map<String,Object>t=one("SELECT * FROM manacommunity.education_learning_tasks WHERE id=? AND institution_id=? AND community_id=?",taskId,institutionId,cid);requireManageSection(actor,institutionId,num(t,"section_id"),num(t,"academic_year_id"),num(t,"course_id"));return jdbc.queryForList("SELECT x.id,x.student_id,x.submitted_by,x.answer_text,x.media_id,x.status,x.submitted_at,x.score,x.grade,x.feedback,x.graded_at,s.given_name,s.family_name FROM manacommunity.education_learning_submissions x JOIN manacommunity.education_students s ON s.id=x.student_id AND s.community_id=x.community_id WHERE x.task_id=? AND x.community_id=? ORDER BY s.family_name,s.given_name",taskId,cid);
    }

    @Transactional
    public Map<String,Object> gradeSubmission(UserPrincipal actor,long institutionId,long submissionId,Map<String,Object>b) {
        long cid=community(actor);Map<String,Object>x=one("SELECT x.*,t.section_id,t.academic_year_id,t.course_id,t.maximum_score,t.grading_scale_name FROM manacommunity.education_learning_submissions x JOIN manacommunity.education_learning_tasks t ON t.id=x.task_id AND t.community_id=x.community_id WHERE x.id=? AND x.institution_id=? AND x.community_id=? FOR UPDATE",submissionId,institutionId,cid);requireManageSection(actor,institutionId,num(x,"section_id"),num(x,"academic_year_id"),num(x,"course_id"));double score=decimal(b,"score");Double max=x.get("maximum_score")==null?null:((Number)x.get("maximum_score")).doubleValue();if(score<0||(max!=null&&score>max))throw bad("Score must be between zero and the task maximum");String grade=gradeFor(institutionId,cid,Objects.toString(x.get("grading_scale_name"),null),max==null?100:max,score);jdbc.update("UPDATE manacommunity.education_learning_submissions SET score=?,grade=?,feedback=?,status='GRADED',graded_by=?,graded_at=NOW() WHERE id=? AND community_id=?",score,grade,b.get("feedback"),user(actor),submissionId,cid);return one("SELECT * FROM manacommunity.education_learning_submissions WHERE id=? AND community_id=?",submissionId,cid);
    }

    @Transactional
    public Map<String,Object> createExamination(UserPrincipal actor,long institutionId,Map<String,Object>b) {
        long cid=community(actor),branch=num(b,"branchId"),section=num(b,"sectionId"),year=num(b,"academicYearId"),course=num(b,"courseId");requireManageSection(actor,institutionId,section,year,course);one("SELECT id FROM manacommunity.education_sections WHERE id=? AND institution_id=? AND community_id=? AND branch_id=? AND academic_year_id=?",section,institutionId,cid,branch,year);
        double maximum=decimal(b,"maximumScore");Object pass=b.get("passingScore");if(maximum<=0||(pass!=null&&(((Number)pass).doubleValue()<0||((Number)pass).doubleValue()>maximum)))throw bad("Invalid maximumScore or passingScore");String status=value(b,"status","SCHEDULED").toUpperCase(Locale.ROOT);if(!Set.of("SCHEDULED","COMPLETED").contains(status))throw bad("Invalid examination status");validateScale(institutionId,cid,b.get("gradingScaleName"));
        Long id=jdbc.queryForObject("INSERT INTO manacommunity.education_examinations(institution_id,community_id,branch_id,section_id,academic_year_id,course_id,title,exam_date,starts_at,ends_at,maximum_score,passing_score,grading_scale_name,instructions,status,created_by) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?) RETURNING id",Long.class,institutionId,cid,branch,section,year,course,required(b,"title"),date(b,"examDate"),optionalTime(b,"startsAt"),optionalTime(b,"endsAt"),maximum,pass,b.get("gradingScaleName"),b.get("instructions"),status,user(actor));return one("SELECT * FROM manacommunity.education_examinations WHERE id=? AND community_id=?",id,cid);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> examinations(UserPrincipal actor,long institutionId,long sectionId,Long yearId) {
        long cid=community(actor);requireReadSection(actor,institutionId,sectionId,yearId);String sql="SELECT e.*,c.name AS course_name FROM manacommunity.education_examinations e JOIN manacommunity.education_courses c ON c.id=e.course_id AND c.community_id=e.community_id WHERE e.institution_id=? AND e.community_id=? AND e.section_id=?";if(yearId!=null)return jdbc.queryForList(sql+" AND e.academic_year_id=? ORDER BY e.exam_date",institutionId,cid,sectionId,yearId);return jdbc.queryForList(sql+" ORDER BY e.exam_date",institutionId,cid,sectionId);
    }

    @Transactional
    public Map<String,Object> recordExamMark(UserPrincipal actor,long institutionId,long examId,long studentId,Map<String,Object>b) {
        long cid=community(actor);Map<String,Object>exam=one("SELECT * FROM manacommunity.education_examinations WHERE id=? AND institution_id=? AND community_id=? AND status='COMPLETED'",examId,institutionId,cid);requireManageSection(actor,institutionId,num(exam,"section_id"),num(exam,"academic_year_id"),num(exam,"course_id"));one("SELECT id FROM manacommunity.education_student_enrollments WHERE student_id=? AND institution_id=? AND community_id=? AND section_id=? AND academic_year_id=?",studentId,institutionId,cid,num(exam,"section_id"),num(exam,"academic_year_id"));double score=decimal(b,"score"),max=((Number)exam.get("maximum_score")).doubleValue();if(score<0||score>max)throw bad("Score must be between zero and the examination maximum");String grade=gradeFor(institutionId,cid,Objects.toString(exam.get("grading_scale_name"),null),max,score);
        Long id=jdbc.queryForObject("INSERT INTO manacommunity.education_exam_marks(institution_id,community_id,examination_id,student_id,score,grade,remarks,graded_by) VALUES (?,?,?,?,?,?,?,?) ON CONFLICT (examination_id,student_id) DO UPDATE SET score=EXCLUDED.score,grade=EXCLUDED.grade,remarks=EXCLUDED.remarks,graded_by=EXCLUDED.graded_by,graded_at=NOW() RETURNING id",Long.class,institutionId,cid,examId,studentId,score,grade,b.get("remarks"),user(actor));return one("SELECT * FROM manacommunity.education_exam_marks WHERE id=? AND community_id=?",id,cid);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> examMarks(UserPrincipal actor,long institutionId,long examId) {
        long cid=community(actor);Map<String,Object>e=one("SELECT * FROM manacommunity.education_examinations WHERE id=? AND institution_id=? AND community_id=?",examId,institutionId,cid);requireManageSection(actor,institutionId,num(e,"section_id"),num(e,"academic_year_id"),num(e,"course_id"));return jdbc.queryForList("SELECT m.*,s.given_name,s.family_name FROM manacommunity.education_exam_marks m JOIN manacommunity.education_students s ON s.id=m.student_id AND s.community_id=m.community_id WHERE m.examination_id=? AND m.community_id=? ORDER BY s.family_name,s.given_name",examId,cid);
    }

    @Transactional
    public Map<String,Object> examinationStatus(UserPrincipal actor,long institutionId,long examId,String status) {
        long cid=community(actor);Map<String,Object>e=one("SELECT * FROM manacommunity.education_examinations WHERE id=? AND institution_id=? AND community_id=? FOR UPDATE",examId,institutionId,cid);requireManageSection(actor,institutionId,num(e,"section_id"),num(e,"academic_year_id"),num(e,"course_id"));String next=status.toUpperCase(Locale.ROOT);if(!Set.of("COMPLETED","CANCELLED").contains(next)||"CANCELLED".equals(e.get("status")))throw bad("Exam can transition from scheduled to completed or cancelled");jdbc.update("UPDATE manacommunity.education_examinations SET status=?,updated_at=NOW() WHERE id=? AND community_id=?",next,examId,cid);return one("SELECT * FROM manacommunity.education_examinations WHERE id=? AND community_id=?",examId,cid);
    }

    @Transactional
    public Map<String,Object> createGradingScale(UserPrincipal actor,long institutionId,Map<String,Object>b) {
        long cid=community(actor);requireAdmin(actor,institutionId);String name=required(b,"name"),grade=required(b,"grade");double min=decimal(b,"minimumPercent"),max=decimal(b,"maximumPercent");if(min<0||max>100||max<=min)throw bad("Grade percentages must satisfy 0 <= minimum < maximum <= 100");Integer overlap=jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_grading_scales WHERE institution_id=? AND community_id=? AND name=? AND minimum_percent<? AND maximum_percent>?",Integer.class,institutionId,cid,name,max,min);if(overlap!=null&&overlap>0)throw bad("Grade ranges may not overlap");Long id=jdbc.queryForObject("INSERT INTO manacommunity.education_grading_scales(institution_id,community_id,name,minimum_percent,maximum_percent,grade,description,created_by) VALUES (?,?,?,?,?,?,?,?) RETURNING id",Long.class,institutionId,cid,name,min,max,grade,b.get("description"),user(actor));return one("SELECT * FROM manacommunity.education_grading_scales WHERE id=? AND community_id=?",id,cid);
    }

    @Transactional
    public Map<String,Object> generateReportCard(UserPrincipal actor,long institutionId,long studentId,Map<String,Object>b) {
        long cid=community(actor),year=num(b,"academicYearId");requireAdmin(actor,institutionId);Map<String,Object>s=one("SELECT * FROM manacommunity.education_students WHERE id=? AND institution_id=? AND community_id=?",studentId,institutionId,cid);one("SELECT id FROM manacommunity.education_academic_years WHERE id=? AND institution_id=? AND community_id=?",year,institutionId,cid);String term=required(b,"term");
        Integer alreadyPublished=jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_report_cards WHERE student_id=? AND institution_id=? AND community_id=? AND academic_year_id=? AND term=? AND status='PUBLISHED'",Integer.class,studentId,institutionId,cid,year,term);if(alreadyPublished!=null&&alreadyPublished>0)throw bad("A published report card is immutable");
        Map<String,Object>snapshot=new LinkedHashMap<>();snapshot.put("student",Map.of("studentCode",Objects.toString(s.get("student_code"),""),"givenName",s.get("given_name"),"familyName",Objects.toString(s.get("family_name"),"")));snapshot.put("attendance",jdbc.queryForMap("SELECT COUNT(*) AS total,COUNT(*) FILTER (WHERE status='PRESENT') AS present,COUNT(*) FILTER (WHERE status='ABSENT') AS absent,COUNT(*) FILTER (WHERE status='LATE') AS late FROM manacommunity.education_attendance_records WHERE student_id=? AND institution_id=? AND community_id=? AND academic_year_id=?",studentId,institutionId,cid,year));snapshot.put("examinations",jdbc.queryForList("SELECT e.title,e.exam_date,e.maximum_score,m.score,m.grade,m.remarks,c.name AS course FROM manacommunity.education_exam_marks m JOIN manacommunity.education_examinations e ON e.id=m.examination_id AND e.community_id=m.community_id JOIN manacommunity.education_courses c ON c.id=e.course_id AND c.community_id=e.community_id WHERE m.student_id=? AND m.institution_id=? AND m.community_id=? AND e.academic_year_id=? ORDER BY e.exam_date",studentId,institutionId,cid,year));snapshot.put("academicRecords",jdbc.queryForList("SELECT title,record_type,grade,score,maximum_score,comments,achieved_on FROM manacommunity.education_academic_records WHERE student_id=? AND institution_id=? AND community_id=? AND academic_year_id=? ORDER BY achieved_on",studentId,institutionId,cid,year));
        String json;try{json=mapper.writeValueAsString(snapshot);}catch(JsonProcessingException e){throw new IllegalStateException("Could not generate report card",e);}
        Long id=jdbc.queryForObject("INSERT INTO manacommunity.education_report_cards(institution_id,community_id,student_id,academic_year_id,term,snapshot,generated_by) VALUES (?,?,?,?,?,?::jsonb,?) ON CONFLICT (student_id,academic_year_id,term) DO UPDATE SET snapshot=EXCLUDED.snapshot,status='DRAFT',generated_by=EXCLUDED.generated_by,generated_at=NOW(),published_by=NULL,published_at=NULL RETURNING id",Long.class,institutionId,cid,studentId,year,term,json,user(actor));return reportCard(id,cid);
    }

    @Transactional
    public Map<String,Object> publishReportCard(UserPrincipal actor,long institutionId,long reportId) {
        long cid=community(actor);requireAdmin(actor,institutionId);int n=jdbc.update("UPDATE manacommunity.education_report_cards SET status='PUBLISHED',published_by=?,published_at=NOW() WHERE id=? AND institution_id=? AND community_id=? AND status='DRAFT'",user(actor),reportId,institutionId,cid);if(n==0)throw notFound("Draft report card not found");return reportCard(reportId,cid);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> reportCards(UserPrincipal actor,long institutionId,long studentId) {
        long cid=community(actor);if(!isStaff(actor,institutionId)&&!isGuardian(actor,studentId,cid))throw forbidden("You cannot access this report card");List<Map<String,Object>>rows=jdbc.queryForList("SELECT id,student_id,academic_year_id,term,status,snapshot::text AS snapshot,generated_at,published_at FROM manacommunity.education_report_cards WHERE institution_id=? AND community_id=? AND student_id=? AND (status='PUBLISHED' OR ?)",institutionId,cid,studentId,isStaff(actor,institutionId));return rows;
    }

    @Transactional
    public Map<String,Object> issueCertificate(UserPrincipal actor,long institutionId,long studentId,Map<String,Object>b) {
        long cid=community(actor);requireAdmin(actor,institutionId);one("SELECT id FROM manacommunity.education_students WHERE id=? AND institution_id=? AND community_id=?",studentId,institutionId,cid);String number=value(b,"certificateNumber","CERT-"+institutionId+"-"+UUID.randomUUID().toString().substring(0,8).toUpperCase(Locale.ROOT));byte[] bytes=new byte[32];secureRandom.nextBytes(bytes);String token=Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);UUID mediaId=b.get("mediaId")==null?null:uuid(b.get("mediaId"));if(mediaId!=null){var file=media.findByExternalIdAndCommunityIdAndDeletedFalse(mediaId,cid).orElseThrow(()->bad("Certificate file not found"));if(file.getModule()!=MediaModule.EDUCATION||!("certificate-"+studentId).equals(file.getModuleId())||!Objects.equals(file.getUploadedBy(),user(actor)))throw bad("Certificate file must be uploaded for this student by this user");}
        Long id=jdbc.queryForObject("INSERT INTO manacommunity.education_certificates(institution_id,community_id,student_id,certificate_number,certificate_type,title,issued_on,media_id,verification_hash,issued_by) VALUES (?,?,?,?,?,?,?,?,?,?) RETURNING id",Long.class,institutionId,cid,studentId,number,required(b,"certificateType").toUpperCase(Locale.ROOT),required(b,"title"),optionalDate(b,"issuedOn")==null?Date.valueOf(LocalDate.now()):optionalDate(b,"issuedOn"),mediaId,sha256(token),user(actor));Map<String,Object>result=one("SELECT id,student_id,certificate_number,certificate_type,title,issued_on,status FROM manacommunity.education_certificates WHERE id=? AND community_id=?",id,cid);result.put("verificationToken",token);return result;
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> certificates(UserPrincipal actor,long institutionId,long studentId) {
        long cid=community(actor);if(!isStaff(actor,institutionId)&&!isGuardian(actor,studentId,cid))throw forbidden("You cannot access these certificates");return jdbc.queryForList("SELECT id,student_id,certificate_number,certificate_type,title,issued_on,status,media_id FROM manacommunity.education_certificates WHERE institution_id=? AND community_id=? AND student_id=? AND status='ACTIVE' ORDER BY issued_on DESC",institutionId,cid,studentId);
    }

    @Transactional
    public Map<String,Object> verifyCertificate(UserPrincipal actor,String token) {
        long cid=community(actor);return jdbc.queryForMap("SELECT certificate_number,certificate_type,title,issued_on,status,s.given_name,s.family_name,i.name AS institution_name FROM manacommunity.education_certificates c JOIN manacommunity.education_students s ON s.id=c.student_id AND s.community_id=c.community_id JOIN manacommunity.education_institutions i ON i.id=c.institution_id AND i.community_id=c.community_id WHERE c.verification_hash=? AND c.community_id=? AND c.status='ACTIVE'",sha256(token),cid);
    }

    @Transactional
    public Map<String,Object> revokeCertificate(UserPrincipal actor,long institutionId,long certificateId) {
        long cid=community(actor);requireAdmin(actor,institutionId);int n=jdbc.update("UPDATE manacommunity.education_certificates SET status='REVOKED',revoked_by=?,revoked_at=NOW() WHERE id=? AND institution_id=? AND community_id=? AND status='ACTIVE'",user(actor),certificateId,institutionId,cid);if(n==0)throw notFound("Active certificate not found");return Map.of("revoked",true);
    }

    @Transactional
    public Map<String,Object> createVirtualClass(UserPrincipal actor,long institutionId,Map<String,Object>b) {
        long cid=community(actor),branch=num(b,"branchId"),section=num(b,"sectionId"),year=num(b,"academicYearId"),course=num(b,"courseId"),teacher=num(b,"teacherUserId");requireManageSection(actor,institutionId,section,year,course);if(!isAdmin(actor,institutionId)&&teacher!=user(actor))throw forbidden("Teachers may only create their own classroom sessions");one("SELECT id FROM manacommunity.education_sections WHERE id=? AND institution_id=? AND community_id=? AND branch_id=? AND academic_year_id=?",section,institutionId,cid,branch,year);if(!isTeacher(institutionId,cid,teacher))throw bad("teacherUserId must have active TEACHER membership");requireTeacherAllocation(institutionId,cid,section,year,course,teacher);String url=required(b,"joinUrl");try{URI uri=URI.create(url);if(!"https".equalsIgnoreCase(uri.getScheme())||uri.getHost()==null)throw bad("joinUrl must be a valid HTTPS URL");}catch(IllegalArgumentException e){throw bad("joinUrl must be a valid HTTPS URL");}
        Long id=jdbc.queryForObject("INSERT INTO manacommunity.education_virtual_classrooms(institution_id,community_id,branch_id,section_id,academic_year_id,course_id,teacher_user_id,title,provider,join_url,starts_at,ends_at,created_by) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?) RETURNING id",Long.class,institutionId,cid,branch,section,year,course,teacher,required(b,"title"),value(b,"provider","OTHER"),url,timestamp(b,"startsAt"),timestamp(b,"endsAt"),user(actor));return one("SELECT id,section_id,academic_year_id,course_id,teacher_user_id,title,provider,join_url,starts_at,ends_at,status FROM manacommunity.education_virtual_classrooms WHERE id=? AND community_id=?",id,cid);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> virtualClasses(UserPrincipal actor,long institutionId,long sectionId) {
        long cid=community(actor);requireReadSection(actor,institutionId,sectionId,null);return jdbc.queryForList("SELECT id,section_id,academic_year_id,course_id,teacher_user_id,title,provider,join_url,starts_at,ends_at,status FROM manacommunity.education_virtual_classrooms WHERE institution_id=? AND community_id=? AND section_id=? AND status IN ('SCHEDULED','LIVE') AND ends_at>=NOW() ORDER BY starts_at",institutionId,cid,sectionId);
    }

    @Transactional
    public Map<String,Object> createQuestion(UserPrincipal actor,long institutionId,Map<String,Object>b) {
        long cid=community(actor);requireAdminOrTeacher(actor,institutionId);long course=num(b,"courseId");one("SELECT id FROM manacommunity.education_courses WHERE id=? AND institution_id=? AND community_id=?",course,institutionId,cid);if(!isAdmin(actor,institutionId)){Integer n=jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_teacher_allocations WHERE institution_id=? AND community_id=? AND course_id=? AND teacher_user_id=? AND active=true",Integer.class,institutionId,cid,course,user(actor));if(n==null||n==0)throw forbidden("Teacher is not allocated to this course");}String type=required(b,"questionType").toUpperCase(Locale.ROOT),difficulty=value(b,"difficulty","MEDIUM").toUpperCase(Locale.ROOT);if(!Set.of("MULTIPLE_CHOICE","TRUE_FALSE","SHORT_ANSWER","ESSAY").contains(type)||!Set.of("EASY","MEDIUM","HARD").contains(difficulty))throw bad("Invalid questionType or difficulty");String choices=b.get("choices")==null?null:json(b.get("choices"));Long id=jdbc.queryForObject("INSERT INTO manacommunity.education_question_bank(institution_id,community_id,course_id,question_type,prompt,choices,answer_key,explanation,difficulty,marks,created_by) VALUES (?,?,?,?,?,?::jsonb,?,?,?,?,?) RETURNING id",Long.class,institutionId,cid,course,type,required(b,"prompt"),choices,b.get("answerKey"),b.get("explanation"),difficulty,b.getOrDefault("marks",1),user(actor));return one("SELECT id,course_id,question_type,prompt,choices,difficulty,marks,active,created_at FROM manacommunity.education_question_bank WHERE id=? AND community_id=?",id,cid);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> questionBank(UserPrincipal actor,long institutionId,long courseId) {
        long cid=community(actor);requireAdminOrTeacher(actor,institutionId);return jdbc.queryForList("SELECT id,course_id,question_type,prompt,choices,answer_key,explanation,difficulty,marks,active,created_at FROM manacommunity.education_question_bank WHERE institution_id=? AND community_id=? AND course_id=? AND active=true ORDER BY created_at DESC",institutionId,cid,courseId);
    }

    @Transactional
    public Map<String,Object> createLessonPlan(UserPrincipal actor,long institutionId,Map<String,Object>b) {
        long cid=community(actor),branch=num(b,"branchId"),section=num(b,"sectionId"),year=num(b,"academicYearId"),course=num(b,"courseId");requireManageSection(actor,institutionId,section,year,course);one("SELECT id FROM manacommunity.education_sections WHERE id=? AND institution_id=? AND community_id=? AND branch_id=? AND academic_year_id=?",section,institutionId,cid,branch,year);
        Long unit=b.get("syllabusUnitId")==null?null:num(b,"syllabusUnitId"),timetable=b.get("timetableEntryId")==null?null:num(b,"timetableEntryId");if(unit!=null)one("SELECT su.id FROM manacommunity.education_syllabus_units su JOIN manacommunity.education_curricula cu ON cu.id=su.curriculum_id AND cu.community_id=su.community_id WHERE su.id=? AND cu.institution_id=? AND cu.community_id=? AND cu.branch_id=? AND cu.class_id=(SELECT class_id FROM manacommunity.education_sections WHERE id=?) AND cu.academic_year_id=? AND cu.course_id=?",unit,institutionId,cid,branch,section,year,course);if(timetable!=null)one("SELECT id FROM manacommunity.education_timetable_entries WHERE id=? AND institution_id=? AND community_id=? AND section_id=? AND academic_year_id=? AND course_id=? AND active=true",timetable,institutionId,cid,section,year,course);
        Long id=jdbc.queryForObject("INSERT INTO manacommunity.education_lesson_plans(institution_id,community_id,branch_id,section_id,academic_year_id,course_id,syllabus_unit_id,timetable_entry_id,lesson_date,title,objectives,lesson_content,materials,created_by) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?) RETURNING id",Long.class,institutionId,cid,branch,section,year,course,unit,timetable,date(b,"lessonDate"),required(b,"title"),b.get("objectives"),b.get("lessonContent"),b.get("materials"),user(actor));return one("SELECT * FROM manacommunity.education_lesson_plans WHERE id=? AND community_id=?",id,cid);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> lessonPlans(UserPrincipal actor,long institutionId,long sectionId) {
        long cid=community(actor);requireReadSection(actor,institutionId,sectionId,null);return jdbc.queryForList("SELECT * FROM manacommunity.education_lesson_plans WHERE institution_id=? AND community_id=? AND section_id=? AND status IN ('PUBLISHED','COMPLETED') ORDER BY lesson_date DESC",institutionId,cid,sectionId);
    }

    @Transactional
    public Map<String,Object> lessonPlanStatus(UserPrincipal actor,long institutionId,long planId,String status) {
        long cid=community(actor);Map<String,Object>p=one("SELECT * FROM manacommunity.education_lesson_plans WHERE id=? AND institution_id=? AND community_id=?",planId,institutionId,cid);requireManageSection(actor,institutionId,num(p,"section_id"),num(p,"academic_year_id"),num(p,"course_id"));String next=status.toUpperCase(Locale.ROOT);if(!Set.of("DRAFT","PUBLISHED","COMPLETED","CANCELLED").contains(next))throw bad("Invalid lesson plan status");jdbc.update("UPDATE manacommunity.education_lesson_plans SET status=?,updated_at=NOW() WHERE id=? AND community_id=?",next,planId,cid);return one("SELECT * FROM manacommunity.education_lesson_plans WHERE id=? AND community_id=?",planId,cid);
    }

    @Transactional
    public Map<String,Object> createLearningMaterial(UserPrincipal actor,long institutionId,Map<String,Object>b) {
        long cid=community(actor),branch=num(b,"branchId"),section=num(b,"sectionId"),year=num(b,"academicYearId"),course=num(b,"courseId");
        requireManageSection(actor,institutionId,section,year,course);
        one("SELECT id FROM manacommunity.education_sections WHERE id=? AND institution_id=? AND community_id=? AND branch_id=? AND academic_year_id=?",section,institutionId,cid,branch,year);
        String type=required(b,"materialType").toUpperCase(Locale.ROOT);
        if(!Set.of("NOTE","LINK","VIDEO_LINK","SLIDES","DOCUMENT").contains(type))throw bad("Invalid materialType");
        String url=b.get("resourceUrl")==null?null:b.get("resourceUrl").toString().trim();
        if(url!=null&&!url.isBlank()){URI uri=URI.create(url);if(!"https".equalsIgnoreCase(uri.getScheme())||uri.getHost()==null)throw bad("resourceUrl must be a valid HTTPS URL");}
        UUID mediaId=b.get("mediaId")==null?null:uuid(b.get("mediaId"));
        Long id=jdbc.queryForObject("INSERT INTO manacommunity.education_learning_materials(institution_id,community_id,branch_id,section_id,academic_year_id,course_id,lesson_plan_id,material_type,title,summary,resource_url,media_id,status,created_by) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?) RETURNING id",
                Long.class,institutionId,cid,branch,section,year,course,b.get("lessonPlanId")==null?null:num(b,"lessonPlanId"),type,required(b,"title"),b.get("summary"),url,mediaId,value(b,"status","PUBLISHED").toUpperCase(Locale.ROOT),user(actor));
        return one("SELECT * FROM manacommunity.education_learning_materials WHERE id=? AND community_id=?",id,cid);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> learningMaterials(UserPrincipal actor,long institutionId,long sectionId) {
        long cid=community(actor);requireReadSection(actor,institutionId,sectionId,null);
        return jdbc.queryForList("SELECT m.*,c.name AS course_name FROM manacommunity.education_learning_materials m JOIN manacommunity.education_courses c ON c.id=m.course_id AND c.community_id=m.community_id WHERE m.institution_id=? AND m.community_id=? AND m.section_id=? AND m.status='PUBLISHED' ORDER BY m.created_at DESC",institutionId,cid,sectionId);
    }

    @Transactional
    public Map<String,Object> createQuiz(UserPrincipal actor,long institutionId,Map<String,Object>b) {
        long cid=community(actor),branch=num(b,"branchId"),section=num(b,"sectionId"),year=num(b,"academicYearId"),course=num(b,"courseId");
        requireManageSection(actor,institutionId,section,year,course);
        one("SELECT id FROM manacommunity.education_sections WHERE id=? AND institution_id=? AND community_id=? AND branch_id=? AND academic_year_id=?",section,institutionId,cid,branch,year);
        double passing=b.get("passingPercent")==null?35.0:decimal(b,"passingPercent");
        if(passing<0||passing>100)throw bad("passingPercent must be between 0 and 100");
        Long id=jdbc.queryForObject("INSERT INTO manacommunity.education_quizzes(institution_id,community_id,branch_id,section_id,academic_year_id,course_id,title,instructions,time_limit_minutes,passing_percent,status,created_by) VALUES (?,?,?,?,?,?,?,?,?,?,?,?) RETURNING id",
                Long.class,institutionId,cid,branch,section,year,course,required(b,"title"),b.get("instructions"),b.get("timeLimitMinutes")==null?null:integer(b,"timeLimitMinutes"),passing,value(b,"status","PUBLISHED").toUpperCase(Locale.ROOT),user(actor));
        return one("SELECT * FROM manacommunity.education_quizzes WHERE id=? AND community_id=?",id,cid);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> quizzes(UserPrincipal actor,long institutionId,long sectionId) {
        long cid=community(actor);requireReadSection(actor,institutionId,sectionId,null);
        return jdbc.queryForList("SELECT q.*,c.name AS course_name,(SELECT COUNT(*) FROM manacommunity.education_quiz_questions qq WHERE qq.quiz_id=q.id) AS question_count FROM manacommunity.education_quizzes q JOIN manacommunity.education_courses c ON c.id=q.course_id AND c.community_id=q.community_id WHERE q.institution_id=? AND q.community_id=? AND q.section_id=? AND q.status='PUBLISHED' ORDER BY q.created_at DESC",institutionId,cid,sectionId);
    }

    @Transactional
    public Map<String,Object> addQuizQuestion(UserPrincipal actor,long institutionId,long quizId,Map<String,Object>b) {
        long cid=community(actor);Map<String,Object>q=one("SELECT * FROM manacommunity.education_quizzes WHERE id=? AND institution_id=? AND community_id=?",quizId,institutionId,cid);
        requireManageSection(actor,institutionId,num(q,"section_id"),num(q,"academic_year_id"),num(q,"course_id"));
        long questionId=num(b,"questionId");
        one("SELECT id FROM manacommunity.education_question_bank WHERE id=? AND institution_id=? AND community_id=? AND active=true",questionId,institutionId,cid);
        int seq=b.get("sequenceNumber")==null?1:integer(b,"sequenceNumber");
        double marks=b.get("marks")==null?1.0:decimal(b,"marks");
        Long id=jdbc.queryForObject("INSERT INTO manacommunity.education_quiz_questions(quiz_id,institution_id,community_id,question_id,sequence_number,marks) VALUES (?,?,?,?,?,?) RETURNING id",Long.class,quizId,institutionId,cid,questionId,seq,marks);
        return one("SELECT * FROM manacommunity.education_quiz_questions WHERE id=? AND community_id=?",id,cid);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> quizQuestions(UserPrincipal actor,long institutionId,long quizId) {
        long cid=community(actor);Map<String,Object>q=one("SELECT * FROM manacommunity.education_quizzes WHERE id=? AND institution_id=? AND community_id=?",quizId,institutionId,cid);
        requireReadSection(actor,institutionId,num(q,"section_id"),num(q,"academic_year_id"));
        boolean staff=isStaff(actor,institutionId);
        return jdbc.queryForList("SELECT qq.id,qq.quiz_id,qq.question_id,qq.sequence_number,qq.marks,qb.question_type,qb.prompt,qb.choices,qb.difficulty,"+(staff?"qb.answer_key":"NULL AS answer_key")+" FROM manacommunity.education_quiz_questions qq JOIN manacommunity.education_question_bank qb ON qb.id=qq.question_id AND qb.community_id=qq.community_id WHERE qq.quiz_id=? AND qq.community_id=? ORDER BY qq.sequence_number",quizId,cid);
    }

    @Transactional
    public Map<String,Object> submitQuizAttempt(UserPrincipal actor,long institutionId,long quizId,long studentId,Map<String,Object>b) {
        long cid=community(actor);Map<String,Object>quiz=one("SELECT * FROM manacommunity.education_quizzes WHERE id=? AND institution_id=? AND community_id=? AND status='PUBLISHED'",quizId,institutionId,cid);
        if(!isGuardian(actor,studentId,cid)&&!isLinkedStudent(actor,institutionId,studentId,cid)&&!isStaff(actor,institutionId))throw forbidden("Student, guardian, or staff access is required");
        one("SELECT id FROM manacommunity.education_student_enrollments WHERE student_id=? AND institution_id=? AND community_id=? AND section_id=? AND academic_year_id=? AND status='ACTIVE'",studentId,institutionId,cid,num(quiz,"section_id"),num(quiz,"academic_year_id"));
        Object rawAnswers=b.get("answers");
        if(!(rawAnswers instanceof Map<?,?> answerMap))throw bad("answers object mapping questionId -> response is required");
        List<Map<String,Object>> questions=jdbc.queryForList("SELECT qq.question_id,qq.marks,qb.question_type,qb.answer_key FROM manacommunity.education_quiz_questions qq JOIN manacommunity.education_question_bank qb ON qb.id=qq.question_id AND qb.community_id=qq.community_id WHERE qq.quiz_id=? AND qq.community_id=?",quizId,cid);
        double score=0, maxScore=0;
        for(Map<String,Object> item:questions){
            double marks=item.get("marks")==null?1.0:((Number)item.get("marks")).doubleValue();
            maxScore+=marks;
            String qid=String.valueOf(item.get("question_id"));
            Object given=answerMap.get(qid);
            String key=Objects.toString(item.get("answer_key"),"").trim();
            if(given!=null&&!key.isBlank()&&key.equalsIgnoreCase(given.toString().trim()))score+=marks;
        }
        double passPct=quiz.get("passing_percent")==null?35.0:((Number)quiz.get("passing_percent")).doubleValue();
        boolean passed=maxScore>0&&(score*100.0/maxScore)>=passPct;
        Long id=jdbc.queryForObject("INSERT INTO manacommunity.education_quiz_attempts(quiz_id,institution_id,community_id,student_id,submitted_by,answers,score,max_score,passed,status) VALUES (?,?,?,?,?,?::jsonb,?,?,?,'GRADED') RETURNING id",
                Long.class,quizId,institutionId,cid,studentId,user(actor),json(answerMap),score,maxScore,passed);
        return one("SELECT * FROM manacommunity.education_quiz_attempts WHERE id=? AND community_id=?",id,cid);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> quizAttempts(UserPrincipal actor,long institutionId,long quizId) {
        long cid=community(actor);Map<String,Object>quiz=one("SELECT * FROM manacommunity.education_quizzes WHERE id=? AND institution_id=? AND community_id=?",quizId,institutionId,cid);
        requireReadSection(actor,institutionId,num(quiz,"section_id"),num(quiz,"academic_year_id"));
        if(isStaff(actor,institutionId))return jdbc.queryForList("SELECT a.*,s.given_name,s.family_name FROM manacommunity.education_quiz_attempts a JOIN manacommunity.education_students s ON s.id=a.student_id AND s.community_id=a.community_id WHERE a.quiz_id=? AND a.community_id=? ORDER BY a.submitted_at DESC",quizId,cid);
        return jdbc.queryForList("SELECT a.*,s.given_name,s.family_name FROM manacommunity.education_quiz_attempts a JOIN manacommunity.education_students s ON s.id=a.student_id AND s.community_id=a.community_id WHERE a.quiz_id=? AND a.community_id=? AND (EXISTS(SELECT 1 FROM manacommunity.education_student_guardians g WHERE g.student_id=a.student_id AND g.community_id=a.community_id AND g.guardian_user_id=? AND g.status='ACTIVE') OR EXISTS(SELECT 1 FROM manacommunity.education_student_accounts sa WHERE sa.student_id=a.student_id AND sa.community_id=a.community_id AND sa.user_id=?)) ORDER BY a.submitted_at DESC",quizId,cid,user(actor),user(actor));
    }

    private boolean isLinkedStudent(UserPrincipal p,long institutionId,long student,long cid){Integer n=jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_student_accounts WHERE institution_id=? AND community_id=? AND student_id=? AND user_id=?",Integer.class,institutionId,cid,student,user(p));return n!=null&&n>0;}

    @Transactional
    public Map<String,Object> createCourseOutcome(UserPrincipal actor,long institutionId,long courseId,Map<String,Object>b) {
        long cid=community(actor);requireAdminOrTeacher(actor,institutionId);
        one("SELECT id FROM manacommunity.education_courses WHERE id=? AND institution_id=? AND community_id=?",courseId,institutionId,cid);
        Long id=jdbc.queryForObject("INSERT INTO manacommunity.education_course_outcomes(institution_id,community_id,course_id,code,description,bloom_level) VALUES (?,?,?,?,?,?) RETURNING id",
                Long.class,institutionId,cid,courseId,required(b,"code").toUpperCase(Locale.ROOT),required(b,"description"),value(b,"bloomLevel","UNDERSTAND").toUpperCase(Locale.ROOT));
        return one("SELECT * FROM manacommunity.education_course_outcomes WHERE id=? AND community_id=?",id,cid);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> courseOutcomes(UserPrincipal actor,long institutionId,long courseId) {
        long cid=community(actor);memberRole(actor,institutionId);
        return jdbc.queryForList("SELECT * FROM manacommunity.education_course_outcomes WHERE institution_id=? AND community_id=? AND course_id=? ORDER BY code",institutionId,cid,courseId);
    }

    @Transactional
    public Map<String,Object> createProgramOutcome(UserPrincipal actor,long institutionId,Map<String,Object>b) {
        long cid=community(actor);requireAdmin(actor,institutionId);
        Long deptId=b.get("departmentId")==null?null:num(b,"departmentId");
        Long id=jdbc.queryForObject("INSERT INTO manacommunity.education_program_outcomes(institution_id,community_id,department_id,code,description) VALUES (?,?,?,?,?) RETURNING id",
                Long.class,institutionId,cid,deptId,required(b,"code").toUpperCase(Locale.ROOT),required(b,"description"));
        return one("SELECT * FROM manacommunity.education_program_outcomes WHERE id=? AND community_id=?",id,cid);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> programOutcomes(UserPrincipal actor,long institutionId) {
        long cid=community(actor);memberRole(actor,institutionId);
        return jdbc.queryForList("SELECT * FROM manacommunity.education_program_outcomes WHERE institution_id=? AND community_id=? ORDER BY code",institutionId,cid);
    }

    @Transactional
    public Map<String,Object> mapCoPo(UserPrincipal actor,long institutionId,Map<String,Object>b) {
        long cid=community(actor);requireAdminOrTeacher(actor,institutionId);
        long coId=num(b,"courseOutcomeId"),poId=num(b,"programOutcomeId");
        int level=integer(b,"correlationLevel");
        if(level<1||level>3)throw bad("correlationLevel must be 1, 2, or 3");
        one("SELECT id FROM manacommunity.education_course_outcomes WHERE id=? AND institution_id=? AND community_id=?",coId,institutionId,cid);
        one("SELECT id FROM manacommunity.education_program_outcomes WHERE id=? AND institution_id=? AND community_id=?",poId,institutionId,cid);
        Long id=jdbc.queryForObject("INSERT INTO manacommunity.education_co_po_mappings(institution_id,community_id,course_outcome_id,program_outcome_id,correlation_level) VALUES (?,?,?,?,?) ON CONFLICT (course_outcome_id,program_outcome_id) DO UPDATE SET correlation_level=EXCLUDED.correlation_level RETURNING id",
                Long.class,institutionId,cid,coId,poId,level);
        return one("SELECT * FROM manacommunity.education_co_po_mappings WHERE id=? AND community_id=?",id,cid);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> coPoMappings(UserPrincipal actor,long institutionId) {
        long cid=community(actor);memberRole(actor,institutionId);
        return jdbc.queryForList("SELECT m.*,co.code AS co_code,po.code AS po_code,c.name AS course_name FROM manacommunity.education_co_po_mappings m JOIN manacommunity.education_course_outcomes co ON co.id=m.course_outcome_id JOIN manacommunity.education_program_outcomes po ON po.id=m.program_outcome_id JOIN manacommunity.education_courses c ON c.id=co.course_id WHERE m.institution_id=? AND m.community_id=? ORDER BY co.code,po.code",institutionId,cid);
    }

    @Transactional
    public Map<String,Object> issueHallTicket(UserPrincipal actor,long institutionId,long examId,Map<String,Object>b) {
        long cid=community(actor);requireAdmin(actor,institutionId);
        one("SELECT id FROM manacommunity.education_examinations WHERE id=? AND institution_id=? AND community_id=?",examId,institutionId,cid);
        long studentId=num(b,"studentId");
        one("SELECT id FROM manacommunity.education_students WHERE id=? AND institution_id=? AND community_id=?",studentId,institutionId,cid);
        String code="HT-"+examId+"-"+studentId+"-"+UUID.randomUUID().toString().substring(0,6).toUpperCase(Locale.ROOT);
        Long id=jdbc.queryForObject("INSERT INTO manacommunity.education_exam_hall_tickets(institution_id,community_id,examination_id,student_id,hall_number,seat_number,ticket_code) VALUES (?,?,?,?,?,?,?) ON CONFLICT (examination_id,student_id) DO UPDATE SET hall_number=EXCLUDED.hall_number,seat_number=EXCLUDED.seat_number RETURNING id",
                Long.class,institutionId,cid,examId,studentId,required(b,"hallNumber"),required(b,"seatNumber"),code);
        return one("SELECT * FROM manacommunity.education_exam_hall_tickets WHERE id=? AND community_id=?",id,cid);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> hallTickets(UserPrincipal actor,long institutionId,long examId) {
        long cid=community(actor);
        if(isStaff(actor,institutionId))return jdbc.queryForList("SELECT ht.*,s.given_name,s.family_name,s.admission_number FROM manacommunity.education_exam_hall_tickets ht JOIN manacommunity.education_students s ON s.id=ht.student_id WHERE ht.institution_id=? AND ht.community_id=? AND ht.examination_id=? ORDER BY ht.seat_number",institutionId,cid,examId);
        return jdbc.queryForList("SELECT ht.*,s.given_name,s.family_name FROM manacommunity.education_exam_hall_tickets ht JOIN manacommunity.education_students s ON s.id=ht.student_id JOIN manacommunity.education_student_guardians g ON g.student_id=ht.student_id AND g.community_id=ht.community_id WHERE ht.institution_id=? AND ht.community_id=? AND ht.examination_id=? AND g.guardian_user_id=? AND g.status='ACTIVE'",institutionId,cid,examId,user(actor));
    }

    @Transactional
    public Map<String,Object> requestReevaluation(UserPrincipal actor,long institutionId,long examId,Map<String,Object>b) {
        long cid=community(actor);long studentId=num(b,"studentId");
        if(!isStaff(actor,institutionId)&&!isGuardian(actor,studentId,cid)&&!isLinkedStudent(actor,institutionId,studentId,cid))throw forbidden("Authorization required");
        Map<String,Object>mark=one("SELECT * FROM manacommunity.education_exam_marks WHERE examination_id=? AND student_id=? AND institution_id=? AND community_id=?",examId,studentId,institutionId,cid);
        String type=value(b,"requestType","REVALUATION").toUpperCase(Locale.ROOT);
        if(!Set.of("REVALUATION","SUPPLEMENTARY","MODERATION").contains(type))throw bad("Invalid requestType");
        Long id=jdbc.queryForObject("INSERT INTO manacommunity.education_exam_reevaluations(institution_id,community_id,mark_id,examination_id,student_id,request_type,reason,original_score,requested_by) VALUES (?,?,?,?,?,?,?,?,?) RETURNING id",
                Long.class,institutionId,cid,mark.get("id"),examId,studentId,type,required(b,"reason"),mark.get("score"),user(actor));
        return one("SELECT * FROM manacommunity.education_exam_reevaluations WHERE id=? AND community_id=?",id,cid);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> reevaluations(UserPrincipal actor,long institutionId,long examId) {
        long cid=community(actor);requireAdminOrTeacher(actor,institutionId);
        return jdbc.queryForList("SELECT r.*,s.given_name,s.family_name FROM manacommunity.education_exam_reevaluations r JOIN manacommunity.education_students s ON s.id=r.student_id WHERE r.institution_id=? AND r.community_id=? AND r.examination_id=? ORDER BY r.created_at DESC",institutionId,cid,examId);
    }

    @Transactional
    public Map<String,Object> reviewReevaluation(UserPrincipal actor,long institutionId,long revId,Map<String,Object>b) {
        long cid=community(actor);requireAdmin(actor,institutionId);
        Map<String,Object>rev=one("SELECT * FROM manacommunity.education_exam_reevaluations WHERE id=? AND institution_id=? AND community_id=? FOR UPDATE",revId,institutionId,cid);
        String status=required(b,"status").toUpperCase(Locale.ROOT);
        if(!Set.of("APPROVED","COMPLETED","REJECTED").contains(status))throw bad("Invalid reevaluation status");
        Double updatedScore=b.get("updatedScore")==null?null:decimal(b,"updatedScore");
        if("COMPLETED".equals(status)&&updatedScore!=null) {
            jdbc.update("UPDATE manacommunity.education_exam_marks SET score=?,remarks='Updated via '||?,graded_by=?,graded_at=NOW() WHERE id=? AND community_id=?",
                    updatedScore,rev.get("request_type"),user(actor),rev.get("mark_id"),cid);
        }
        jdbc.update("UPDATE manacommunity.education_exam_reevaluations SET status=?,updated_score=?,reviewed_by=?,updated_at=NOW() WHERE id=?",status,updatedScore,user(actor),revId);
        return one("SELECT * FROM manacommunity.education_exam_reevaluations WHERE id=? AND community_id=?",revId,cid);
    }

    @Transactional(readOnly=true)
    public Map<String,Object> exportReportCard(UserPrincipal actor,long institutionId,long studentId,long reportId) {
        long cid=community(actor);
        if(!isStaff(actor,institutionId)&&!isGuardian(actor,studentId,cid)&&!isLinkedStudent(actor,institutionId,studentId,cid))throw forbidden("You cannot export this report card");
        Map<String,Object>rc=one("SELECT rc.*,i.name AS institution_name,i.board,s.given_name,s.family_name,s.admission_number,s.student_code,rc.snapshot::text AS snapshot_json FROM manacommunity.education_report_cards rc JOIN manacommunity.education_institutions i ON i.id=rc.institution_id JOIN manacommunity.education_students s ON s.id=rc.student_id WHERE rc.id=? AND rc.student_id=? AND rc.institution_id=? AND rc.community_id=?",reportId,studentId,institutionId,cid);
        Map<String,Object>out=new LinkedHashMap<>(rc);
        out.put("printableFormat","REPORT_CARD_V1");
        return out;
    }

    @Transactional(readOnly=true)
    public Map<String,Object> exportCertificate(UserPrincipal actor,long institutionId,long certificateId) {
        long cid=community(actor);
        Map<String,Object>c=one("SELECT c.id,c.student_id,c.certificate_number,c.certificate_type,c.title,c.issued_on,c.status,i.name AS institution_name,i.registration_number,s.given_name,s.family_name,s.admission_number FROM manacommunity.education_certificates c JOIN manacommunity.education_institutions i ON i.id=c.institution_id JOIN manacommunity.education_students s ON s.id=c.student_id WHERE c.id=? AND c.institution_id=? AND c.community_id=?",certificateId,institutionId,cid);
        long studentId=((Number)c.get("student_id")).longValue();
        if(!isStaff(actor,institutionId)&&!isGuardian(actor,studentId,cid)&&!isLinkedStudent(actor,institutionId,studentId,cid))throw forbidden("You cannot export this certificate");
        Map<String,Object>out=new LinkedHashMap<>(c);
        out.put("printableFormat","CERTIFICATE_V1");
        return out;
    }

    @Transactional(readOnly=true)
    public byte[] reportCardPdf(UserPrincipal actor,long institutionId,long studentId,long reportId) {
        Map<String,Object> rc=exportReportCard(actor,institutionId,studentId,reportId);
        List<String> lines=new ArrayList<>();
        lines.add("Institution: "+Objects.toString(rc.get("institution_name"),"")+" ("+Objects.toString(rc.get("board"),"")+")");
        lines.add("Student: "+Objects.toString(rc.get("given_name"),"")+" "+Objects.toString(rc.get("family_name"),"")+"  |  Admission #: "+Objects.toString(rc.get("admission_number"),""));
        lines.add("Term: "+Objects.toString(rc.get("term"),"")+"  |  Status: "+Objects.toString(rc.get("status"),""));
        lines.add("Snapshot Summary:");
        lines.add(Objects.toString(rc.get("snapshot_json"),rc.get("snapshot")+""));
        return EducationPdfRenderer.renderDocument("OFFICIAL REPORT CARD","Report #"+reportId+" | Code: "+Objects.toString(rc.get("student_code"),""),lines,"Verified by Mana Community Education ERP");
    }

    @Transactional(readOnly=true)
    public byte[] certificatePdf(UserPrincipal actor,long institutionId,long studentId,long certificateId) {
        Map<String,Object> c=exportCertificate(actor,institutionId,certificateId);
        if(!Objects.equals(((Number)c.get("student_id")).longValue(),studentId))throw notFound("Certificate not found for student");
        List<String> lines=List.of(
                "Certificate No: "+Objects.toString(c.get("certificate_number"),""),
                "Type: "+Objects.toString(c.get("certificate_type"),"")+"   |   Status: "+Objects.toString(c.get("status"),""),
                "Recipient: "+Objects.toString(c.get("given_name"),"")+" "+Objects.toString(c.get("family_name"),""),
                "Admission Number: "+Objects.toString(c.get("admission_number"),""),
                "Title: "+Objects.toString(c.get("title"),""),
                "Issued On: "+Objects.toString(c.get("issued_on"),""),
                "Institution: "+Objects.toString(c.get("institution_name"),"")+" (Reg: "+Objects.toString(c.get("registration_number"),"")+")"
        );
        return EducationPdfRenderer.renderDocument("OFFICIAL ACADEMIC CERTIFICATE","Mana Community Education ERP",lines,"Verify digitally using certificate verification token");
    }

    @Transactional(readOnly=true)
    public byte[] hallTicketPdf(UserPrincipal actor,long institutionId,long hallTicketId) {
        long cid=community(actor);
        Map<String,Object> ht=one("""
                SELECT ht.*,e.title AS exam_title,e.exam_date,e.starts_at,e.ends_at,c.name AS course_name,
                       s.given_name,s.family_name,s.admission_number,i.name AS institution_name
                FROM manacommunity.education_exam_hall_tickets ht
                JOIN manacommunity.education_examinations e ON e.id=ht.examination_id
                JOIN manacommunity.education_courses c ON c.id=e.course_id
                JOIN manacommunity.education_students s ON s.id=ht.student_id
                JOIN manacommunity.education_institutions i ON i.id=ht.institution_id
                WHERE ht.id=? AND ht.institution_id=? AND ht.community_id=?
                """,hallTicketId,institutionId,cid);
        long studentId=((Number)ht.get("student_id")).longValue();
        if(!isStaff(actor,institutionId)&&!isGuardian(actor,studentId,cid)&&!isLinkedStudent(actor,institutionId,studentId,cid))throw forbidden("You cannot download this hall ticket");
        List<String> lines=List.of(
                "Institution: "+Objects.toString(ht.get("institution_name"),""),
                "Ticket Code: "+Objects.toString(ht.get("ticket_code"),""),
                "Candidate: "+Objects.toString(ht.get("given_name"),"")+" "+Objects.toString(ht.get("family_name"),"")+" ("+Objects.toString(ht.get("admission_number"),"")+")",
                "Examination: "+Objects.toString(ht.get("exam_title"),"")+" - "+Objects.toString(ht.get("course_name"),""),
                "Date & Time: "+Objects.toString(ht.get("exam_date"),"")+" "+Objects.toString(ht.get("starts_at"),"")+" - "+Objects.toString(ht.get("ends_at"),""),
                "Exam Hall: "+Objects.toString(ht.get("hall_number"),"")+"   |   Seat No: "+Objects.toString(ht.get("seat_number"),"")
        );
        return EducationPdfRenderer.renderDocument("EXAMINATION HALL TICKET","Admit Card | Ticket #"+hallTicketId,lines,"Present student ID card along with this hall ticket");
    }

    @Transactional
    public Map<String,Object> draftMcqs(UserPrincipal actor,long institutionId,long courseId,Map<String,Object>b) {
        long cid=community(actor);requireAdminOrTeacher(actor,institutionId);
        Map<String,Object> course=one("SELECT id,name,code FROM manacommunity.education_courses WHERE id=? AND institution_id=? AND community_id=?",courseId,institutionId,cid);
        String topic=required(b,"topic");
        String difficulty=value(b,"difficulty","MEDIUM").toUpperCase(Locale.ROOT);
        if(!Set.of("EASY","MEDIUM","HARD").contains(difficulty))throw bad("difficulty must be EASY, MEDIUM, or HARD");
        int count=Math.min(10,Math.max(1,b.get("count")==null?3:integer(b,"count")));
        boolean autoSave=Boolean.TRUE.equals(b.get("autoSave"));

        String syllabusContext="";
        if(b.get("syllabusUnitId")!=null) {
            long unitId=num(b,"syllabusUnitId");
            List<Map<String,Object>> u=jdbc.queryForList("SELECT title,topics,learning_outcomes FROM manacommunity.education_syllabus_units WHERE id=? AND community_id=?",unitId,cid);
            if(!u.isEmpty()) syllabusContext=u.get(0).toString();
        }

        List<Map<String,Object>> drafts=new ArrayList<>();
        String mode="SYLLABUS_TEMPLATE_DRAFT";
        org.springframework.ai.chat.client.ChatClient client=chatClients==null?null:chatClients.getIfAvailable();
        if(client!=null) {
            try {
                String prompt="Draft "+count+" "+difficulty+" multiple-choice questions for course "+course.get("name")+" on topic \""+topic+"\". Context: "+syllabusContext+". Reply as JSON array of objects with keys: prompt, choices (array of 4 strings), answerKey, explanation.";
                String raw=client.prompt().user(prompt).call().content();
                if(raw!=null && raw.contains("[")) {
                    String jsonSlice=raw.substring(raw.indexOf('['),raw.lastIndexOf(']')+1);
                    List<Map<String,Object>> parsed=mapper.readValue(jsonSlice,new com.fasterxml.jackson.core.type.TypeReference<>(){});
                    if(!parsed.isEmpty()) { drafts.addAll(parsed); mode="AI_GENERATED"; }
                }
            } catch(Exception ignored) {}
        }
        if(drafts.isEmpty()) {
            for(int i=1;i<=count;i++) {
                String qPrompt="["+course.get("name")+" | "+topic+"] Conceptual check #"+i+": Which statement best explains a core principle of "+topic+"?";
                List<String> choices=List.of(
                        "Direct application of "+topic+" fundamentals",
                        "Unrelated empirical assumption",
                        "Deprecated manual heuristic",
                        "None of the above"
                );
                drafts.add(Map.of(
                        "prompt",qPrompt,
                        "choices",choices,
                        "answerKey","Direct application of "+topic+" fundamentals",
                        "explanation","Derived from "+topic+(syllabusContext.isBlank()?"":" ("+syllabusContext+")")
                ));
            }
        }
        List<Long> savedIds=new ArrayList<>();
        if(autoSave) {
            for(Map<String,Object> d:drafts) {
                Map<String,Object> req=new LinkedHashMap<>();
                req.put("courseId",courseId);
                req.put("questionType","MULTIPLE_CHOICE");
                req.put("difficulty",difficulty);
                req.put("prompt",d.get("prompt"));
                req.put("choices",d.get("choices"));
                req.put("answerKey",d.get("answerKey"));
                req.put("explanation",d.get("explanation"));
                req.put("marks",b.getOrDefault("marks",1));
                Map<String,Object> created=createQuestion(actor,institutionId,req);
                savedIds.add(((Number)created.get("id")).longValue());
            }
        }
        return Map.of("generationMode",mode,"courseId",courseId,"topic",topic,"drafts",drafts,"savedQuestionIds",savedIds);
    }

    @Transactional
    public Map<String,Object> draftLessonPlan(UserPrincipal actor,long institutionId,long courseId,Map<String,Object>b) {
        long cid=community(actor);requireAdminOrTeacher(actor,institutionId);
        Map<String,Object> course=one("SELECT id,name FROM manacommunity.education_courses WHERE id=? AND institution_id=? AND community_id=?",courseId,institutionId,cid);
        String topic=required(b,"topic");
        String syllabusContext="";
        if(b.get("syllabusUnitId")!=null) {
            long unitId=num(b,"syllabusUnitId");
            List<Map<String,Object>> u=jdbc.queryForList("SELECT title,topics,learning_outcomes FROM manacommunity.education_syllabus_units WHERE id=? AND community_id=?",unitId,cid);
            if(!u.isEmpty()) syllabusContext=u.get(0).toString();
        }
        String mode="SYLLABUS_TEMPLATE_DRAFT";
        String objectives="Students will understand core concepts, key terminology, and problem-solving patterns for "+topic+".";
        String content="1. Warm-up recap (10m)\n2. Guided concept walkthrough on "+topic+" (20m)\n3. Collaborative exercise & formative check (15m)\n4. Exit ticket & homework preview (5m)";
        org.springframework.ai.chat.client.ChatClient client=chatClients==null?null:chatClients.getIfAvailable();
        if(client!=null) {
            try {
                String generated=client.prompt().user("Create a concise classroom lesson plan outline for course "+course.get("name")+" on topic \""+topic+"\". Context: "+syllabusContext).call().content();
                if(generated!=null&&!generated.isBlank()) { content=generated; mode="AI_GENERATED"; }
            } catch(Exception ignored) {}
        }
        Map<String,Object> savedPlan=null;
        if(Boolean.TRUE.equals(b.get("autoSave"))) {
            Map<String,Object> req=new LinkedHashMap<>(b);
            req.put("courseId",courseId);
            req.putIfAbsent("title","Lesson Plan: "+topic);
            req.putIfAbsent("objectives",objectives);
            req.putIfAbsent("lessonContent",content);
            savedPlan=createLessonPlan(actor,institutionId,req);
        }
        Map<String,Object> out=new LinkedHashMap<>();
        out.put("generationMode",mode);
        out.put("courseId",courseId);
        out.put("topic",topic);
        out.put("title","Lesson Plan: "+topic);
        out.put("objectives",objectives);
        out.put("lessonContent",content);
        if(savedPlan!=null) out.put("savedLessonPlan",savedPlan);
        return out;
    }

    /** OBE CO-PO Attainment Calculation (NBA/NAAC 3-level scale + weighted PO projection). */
    @Transactional(readOnly=true)
    public Map<String,Object> courseObeAttainment(UserPrincipal actor,long institutionId,long courseId,Long academicYearId,double targetPercent) {
        long cid=community(actor);requireAdminOrTeacher(actor,institutionId);
        if(targetPercent<=0||targetPercent>100)throw bad("targetPercent must be between 1 and 100");
        Map<String,Object> course=one("SELECT id,code,name FROM manacommunity.education_courses WHERE id=? AND institution_id=? AND community_id=?",courseId,institutionId,cid);
        String marksSql="""
                SELECT m.student_id,m.score,e.maximum_score,e.id AS exam_id,e.title AS exam_title
                FROM manacommunity.education_exam_marks m
                JOIN manacommunity.education_examinations e ON e.id=m.examination_id AND e.community_id=m.community_id
                WHERE e.institution_id=? AND e.community_id=? AND e.course_id=?
                """+(academicYearId!=null?" AND e.academic_year_id=?":"");
        List<Map<String,Object>> marks=academicYearId!=null
                ? jdbc.queryForList(marksSql,institutionId,cid,courseId,academicYearId)
                : jdbc.queryForList(marksSql,institutionId,cid,courseId);
        int evaluated=marks.size();
        int achieved=0;
        double sumPct=0.0;
        for(Map<String,Object> m:marks) {
            double sc=((Number)m.get("score")).doubleValue();
            double mx=((Number)m.get("maximum_score")).doubleValue();
            double pct=mx>0?(sc*100.0/mx):0.0;
            sumPct+=pct;
            if(pct>=targetPercent) achieved++;
        }
        double attainmentPercent=evaluated==0?0.0:Math.round((achieved*10000.0/evaluated))/100.0;
        double averageScorePercent=evaluated==0?0.0:Math.round((sumPct*100.0/evaluated))/100.0;
        int attainmentLevel=attainmentPercent>=80.0?3:attainmentPercent>=70.0?2:attainmentPercent>=60.0?1:0;

        List<Map<String,Object>> cos=jdbc.queryForList("SELECT id,co_code,description,bloom_level FROM manacommunity.education_course_outcomes WHERE institution_id=? AND community_id=? AND course_id=? ORDER BY co_code",institutionId,cid,courseId);
        List<Map<String,Object>> coAttainments=new ArrayList<>();
        for(Map<String,Object> co:cos) {
            Map<String,Object> item=new LinkedHashMap<>(co);
            item.put("evaluatedCount",evaluated);
            item.put("achievedCount",achieved);
            item.put("attainmentPercent",attainmentPercent);
            item.put("attainmentLevel",attainmentLevel);
            coAttainments.add(item);
        }

        List<Map<String,Object>> mappings=jdbc.queryForList("""
                SELECT m.course_outcome_id,m.program_outcome_id,m.correlation_level,
                       co.co_code,po.po_code,po.description AS po_description
                FROM manacommunity.education_co_po_mappings m
                JOIN manacommunity.education_course_outcomes co ON co.id=m.course_outcome_id
                JOIN manacommunity.education_program_outcomes po ON po.id=m.program_outcome_id
                WHERE m.institution_id=? AND m.community_id=? AND co.course_id=?
                ORDER BY po.po_code,co.co_code
                """,institutionId,cid,courseId);
        Map<String,double[]> poAgg=new LinkedHashMap<>();
        Map<String,String> poDesc=new LinkedHashMap<>();
        for(Map<String,Object> mp:mappings) {
            String poCode=String.valueOf(mp.get("po_code"));
            poDesc.put(poCode,Objects.toString(mp.get("po_description"),""));
            int weight=((Number)mp.get("correlation_level")).intValue();
            double[] acc=poAgg.computeIfAbsent(poCode,k->new double[3]);
            acc[0]+=attainmentLevel*weight;
            acc[1]+=weight;
            acc[2]+=1;
        }
        List<Map<String,Object>> poAttainments=new ArrayList<>();
        for(Map.Entry<String,double[]> e:poAgg.entrySet()) {
            double weightedLevel=e.getValue()[1]==0?0.0:Math.round((e.getValue()[0]/e.getValue()[1])*100.0)/100.0;
            double avgCorr=e.getValue()[2]==0?0.0:Math.round((e.getValue()[1]/e.getValue()[2])*100.0)/100.0;
            poAttainments.add(Map.of(
                    "poCode",e.getKey(),
                    "description",poDesc.getOrDefault(e.getKey(),""),
                    "mappedCoCount",(int)e.getValue()[2],
                    "averageCorrelation",avgCorr,
                    "attainedLevel",weightedLevel,
                    "attainedPercent",Math.round((weightedLevel/3.0)*10000.0)/100.0
            ));
        }

        Map<String,Object> out=new LinkedHashMap<>();
        out.put("course",course);
        out.put("targetPercent",targetPercent);
        out.put("evaluatedMarks",evaluated);
        out.put("studentsAchievingTarget",achieved);
        out.put("averageScorePercent",averageScorePercent);
        out.put("directAttainmentPercent",attainmentPercent);
        out.put("directAttainmentLevel",attainmentLevel);
        out.put("coAttainments",coAttainments);
        out.put("poAttainments",poAttainments);
        return out;
    }

    /** Exam Invigilator Allocation with clash check on same exam date/time window (V630). */
    @Transactional
    public Map<String,Object> assignInvigilator(UserPrincipal actor,long institutionId,long examId,Map<String,Object> b) {
        long cid=community(actor);requireAdmin(actor,institutionId);
        Map<String,Object> exam=one("SELECT * FROM manacommunity.education_examinations WHERE id=? AND institution_id=? AND community_id=?",examId,institutionId,cid);
        long teacherId=num(b,"teacherUserId");
        String role=value(b,"dutyRole","INVIGILATOR").toUpperCase(Locale.ROOT);
        if(!Set.of("CHIEF","INVIGILATOR","RELIEVER").contains(role))throw bad("dutyRole must be CHIEF, INVIGILATOR, or RELIEVER");
        Integer activeStaff=jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_institution_members WHERE institution_id=? AND community_id=? AND user_id=? AND status='ACTIVE' AND role IN ('OWNER','ADMIN','PRINCIPAL','TEACHER','STAFF')",Integer.class,institutionId,cid,teacherId);
        if(activeStaff==null||activeStaff==0)throw bad("Invigilator must have active institution teaching/staff membership");
        Integer clash=jdbc.queryForObject("""
                SELECT COUNT(*) FROM manacommunity.education_exam_invigilators iv
                JOIN manacommunity.education_examinations e ON e.id=iv.examination_id AND e.community_id=iv.community_id
                WHERE iv.institution_id=? AND iv.community_id=? AND iv.teacher_user_id=? AND iv.examination_id<>?
                  AND e.exam_date=? AND e.status<>'CANCELLED'
                  AND (e.starts_at IS NULL OR ?::time IS NULL OR (e.starts_at < COALESCE(?::time, TIME '23:59:59') AND COALESCE(e.ends_at, TIME '23:59:59') > ?::time))
                """,Integer.class,institutionId,cid,teacherId,examId,exam.get("exam_date"),exam.get("starts_at"),exam.get("ends_at"),exam.get("starts_at"));
        if(clash!=null&&clash>0)throw bad("Invigilator is already assigned to an overlapping examination on this date");
        Long id=jdbc.queryForObject("""
                INSERT INTO manacommunity.education_exam_invigilators(institution_id,community_id,examination_id,teacher_user_id,room,duty_role,assigned_by)
                VALUES (?,?,?,?,?,?,?)
                ON CONFLICT (examination_id,teacher_user_id) DO UPDATE SET room=EXCLUDED.room,duty_role=EXCLUDED.duty_role,assigned_by=EXCLUDED.assigned_by,assigned_at=NOW()
                RETURNING id
                """,Long.class,institutionId,cid,examId,teacherId,b.get("room"),role,user(actor));
        return one("SELECT iv.*,u.full_name AS teacher_name,u.email AS teacher_email FROM manacommunity.education_exam_invigilators iv JOIN manacommunity.app_user u ON u.id=iv.teacher_user_id WHERE iv.id=?",id);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> invigilators(UserPrincipal actor,long institutionId,long examId) {
        long cid=community(actor);requireAdminOrTeacher(actor,institutionId);
        return jdbc.queryForList("""
                SELECT iv.*,u.full_name AS teacher_name,u.email AS teacher_email,e.title AS exam_title,e.exam_date,e.starts_at,e.ends_at
                FROM manacommunity.education_exam_invigilators iv
                JOIN manacommunity.app_user u ON u.id=iv.teacher_user_id
                JOIN manacommunity.education_examinations e ON e.id=iv.examination_id
                WHERE iv.institution_id=? AND iv.community_id=? AND iv.examination_id=?
                ORDER BY iv.duty_role,u.full_name
                """,institutionId,cid,examId);
    }

    @Transactional
    public Map<String,Object> removeInvigilator(UserPrincipal actor,long institutionId,long examId,long invigilatorId) {
        long cid=community(actor);requireAdmin(actor,institutionId);
        int n=jdbc.update("DELETE FROM manacommunity.education_exam_invigilators WHERE id=? AND institution_id=? AND community_id=? AND examination_id=?",invigilatorId,institutionId,cid,examId);
        if(n==0)throw notFound("Invigilator assignment not found");
        return Map.of("removed",true,"id",invigilatorId);
    }

    /** Generates printable Examination Question Paper PDF from Question Bank (excluding answer keys). */
    @Transactional(readOnly=true)
    public byte[] questionPaperPdf(UserPrincipal actor,long institutionId,long examId,List<Long> questionIds,Integer limit) {
        long cid=community(actor);requireAdminOrTeacher(actor,institutionId);
        Map<String,Object> exam=one("""
                SELECT e.*,c.name AS course_name,c.code AS course_code,s.name AS section_name,i.name AS institution_name
                FROM manacommunity.education_examinations e
                JOIN manacommunity.education_courses c ON c.id=e.course_id
                JOIN manacommunity.education_sections s ON s.id=e.section_id
                JOIN manacommunity.education_institutions i ON i.id=e.institution_id
                WHERE e.id=? AND e.institution_id=? AND e.community_id=?
                """,examId,institutionId,cid);
        long courseId=((Number)exam.get("course_id")).longValue();
        int maxQ=limit==null?20:Math.max(1,Math.min(100,limit));
        List<Map<String,Object>> bank=jdbc.queryForList(
                "SELECT id,question_type,prompt,choices::text AS choices,difficulty,marks FROM manacommunity.education_question_bank WHERE institution_id=? AND community_id=? AND course_id=? AND active=true ORDER BY id LIMIT ?",
                institutionId,cid,courseId,maxQ);
        if(questionIds!=null&&!questionIds.isEmpty()) {
            Set<Long> pick=new HashSet<>(questionIds);
            bank=bank.stream().filter(q->pick.contains(((Number)q.get("id")).longValue())).toList();
        }
        List<String> lines=new ArrayList<>();
        lines.add("Institution: "+Objects.toString(exam.get("institution_name"),""));
        lines.add("Course: "+Objects.toString(exam.get("course_code"),"")+" - "+Objects.toString(exam.get("course_name"),"")+"  |  Section: "+Objects.toString(exam.get("section_name"),""));
        lines.add("Exam Date: "+Objects.toString(exam.get("exam_date"),"")+"  |  Time: "+Objects.toString(exam.get("starts_at"),"TBA")+" - "+Objects.toString(exam.get("ends_at"),"TBA"));
        lines.add("Max Marks: "+Objects.toString(exam.get("maximum_score"),"")+"  |  Passing Marks: "+Objects.toString(exam.get("passing_score"),"N/A"));
        if(exam.get("instructions")!=null) lines.add("Instructions: "+exam.get("instructions"));
        lines.add("----------------------------------------------------------------------");
        if(bank.isEmpty()) {
            lines.add("No active questions found in question bank for this course.");
        } else {
            int idx=1;
            for(Map<String,Object> q:bank) {
                lines.add("Q"+idx+". ["+q.get("marks")+" Marks | "+q.get("question_type")+"] "+Objects.toString(q.get("prompt"),""));
                if(q.get("choices")!=null&&!q.get("choices").toString().isBlank()) {
                    lines.add("    Options: "+q.get("choices").toString());
                }
                idx++;
            }
        }
        return EducationPdfRenderer.renderDocument(
                "EXAMINATION QUESTION PAPER",
                Objects.toString(exam.get("title"),"Exam #"+examId),
                lines,
                "Confidential Question Paper — Mana Community Education ERP"
        );
    }

    /** Generates Consolidated Section Marks Sheet PDF across all exams for an academic year. */
    @Transactional(readOnly=true)
    public byte[] consolidatedMarksPdf(UserPrincipal actor,long institutionId,long sectionId,Long academicYearId) {
        long cid=community(actor);requireAdminOrTeacher(actor,institutionId);
        Map<String,Object> sec=one("""
                SELECT s.name AS section_name,c.name AS class_name,i.name AS institution_name,y.name AS year_name,s.academic_year_id
                FROM manacommunity.education_sections s
                JOIN manacommunity.education_classes c ON c.id=s.class_id
                JOIN manacommunity.education_institutions i ON i.id=s.institution_id
                JOIN manacommunity.education_academic_years y ON y.id=s.academic_year_id
                WHERE s.id=? AND s.institution_id=? AND s.community_id=?
                """,sectionId,institutionId,cid);
        long yearId=academicYearId!=null?academicYearId:((Number)sec.get("academic_year_id")).longValue();
        List<Map<String,Object>> rows=jdbc.queryForList("""
                SELECT st.admission_number,st.given_name,st.family_name,
                       COUNT(m.id) AS exams_taken,
                       COALESCE(SUM(m.score),0) AS total_score,
                       COALESCE(SUM(e.maximum_score),0) AS total_max
                FROM manacommunity.education_student_enrollments enr
                JOIN manacommunity.education_students st ON st.id=enr.student_id
                LEFT JOIN manacommunity.education_examinations e ON e.section_id=enr.section_id AND e.academic_year_id=enr.academic_year_id AND e.institution_id=enr.institution_id AND e.community_id=enr.community_id
                LEFT JOIN manacommunity.education_exam_marks m ON m.examination_id=e.id AND m.student_id=st.id AND m.community_id=enr.community_id
                WHERE enr.institution_id=? AND enr.community_id=? AND enr.section_id=? AND enr.academic_year_id=? AND enr.status='ACTIVE'
                GROUP BY st.id,st.admission_number,st.given_name,st.family_name
                ORDER BY total_score DESC,st.given_name
                """,institutionId,cid,sectionId,yearId);
        List<String> lines=new ArrayList<>();
        lines.add("Institution: "+Objects.toString(sec.get("institution_name"),""));
        lines.add("Class / Section: "+Objects.toString(sec.get("class_name"),"")+" - "+Objects.toString(sec.get("section_name"),"")+"  |  Academic Year: "+Objects.toString(sec.get("year_name"),""));
        lines.add("Total Enrolled Students: "+rows.size());
        lines.add("----------------------------------------------------------------------");
        lines.add("Rank | Adm No | Student Name | Exams | Score / Max | Percent");
        int rank=1;
        for(Map<String,Object> r:rows) {
            double sc=((Number)r.get("total_score")).doubleValue();
            double mx=((Number)r.get("total_max")).doubleValue();
            double pct=mx>0?Math.round((sc*10000.0/mx))/100.0:0.0;
            String name=(Objects.toString(r.get("given_name"),"")+" "+Objects.toString(r.get("family_name"),"")).trim();
            lines.add(String.format("#%d | %s | %s | %s | %.1f / %.1f | %.1f%%",
                    rank++, Objects.toString(r.get("admission_number"),"-"), name, r.get("exams_taken"), sc, mx, pct));
        }
        return EducationPdfRenderer.renderDocument(
                "CONSOLIDATED MARKS SHEET",
                Objects.toString(sec.get("class_name"),"")+" - "+Objects.toString(sec.get("section_name"),"Section #"+sectionId),
                lines,
                "Generated by Mana Community Education ERP"
        );
    }

    /** Auto-assigns enrolled students into exam rooms and seats cleanly (V632). */
    @Transactional
    public Map<String,Object> autoAssignSeating(UserPrincipal actor,long institutionId,long examId,Map<String,Object> body) {
        long cid=community(actor);requireAdmin(actor,institutionId);
        Map<String,Object> exam=one("SELECT * FROM manacommunity.education_examinations WHERE id=? AND institution_id=? AND community_id=?",examId,institutionId,cid);
        List<String> rooms=new ArrayList<>();
        if(body.get("rooms") instanceof List<?> list) {
            for(Object r:list) if(r!=null&&!r.toString().isBlank()) rooms.add(r.toString().trim());
        } else {
            for(String r:value(body,"roomsCsv","Hall-A").split(",")) if(!r.isBlank()) rooms.add(r.trim());
        }
        if(rooms.isEmpty()) throw bad("At least one room is required for seating allocation");
        int seatsPerRoom=body.get("seatsPerRoom") instanceof Number n?Math.max(1,Math.min(500,n.intValue())):30;
        String seatPrefix=value(body,"seatPrefix","S");
        List<Map<String,Object>> enrolled=jdbc.queryForList("""
                SELECT s.id AS student_id,s.admission_number,s.given_name,s.family_name
                FROM manacommunity.education_student_enrollments enr
                JOIN manacommunity.education_students s ON s.id=enr.student_id
                WHERE enr.institution_id=? AND enr.community_id=? AND enr.section_id=? AND enr.academic_year_id=? AND enr.status='ACTIVE'
                ORDER BY s.admission_number NULLS LAST,s.given_name,s.id
                """,institutionId,cid,exam.get("section_id"),exam.get("academic_year_id"));
        if(enrolled.size()>rooms.size()*seatsPerRoom) {
            throw bad("Insufficient seating capacity: "+enrolled.size()+" students exceed "+(rooms.size()*seatsPerRoom)+" seats");
        }
        jdbc.update("DELETE FROM manacommunity.education_exam_seating_allocations WHERE examination_id=? AND institution_id=? AND community_id=?",examId,institutionId,cid);
        int idx=0;
        for(Map<String,Object> st:enrolled) {
            String room=rooms.get(idx/seatsPerRoom);
            String seat=seatPrefix+String.format("%02d",(idx%seatsPerRoom)+1);
            String roll=Objects.toString(st.get("admission_number"),"STU-"+st.get("student_id"));
            jdbc.update("""
                    INSERT INTO manacommunity.education_exam_seating_allocations
                        (institution_id,community_id,examination_id,student_id,room_number,seat_number,roll_label,assigned_by)
                    VALUES (?,?,?,?,?,?,?,?)
                    """,institutionId,cid,examId,st.get("student_id"),room,seat,roll,user(actor));
            idx++;
        }
        return Map.of("examinationId",examId,"assignedCount",idx,"allocations",seatingAllocations(actor,institutionId,examId));
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> seatingAllocations(UserPrincipal actor,long institutionId,long examId) {
        long cid=community(actor);
        Map<String,Object> exam=one("SELECT id,section_id,academic_year_id FROM manacommunity.education_examinations WHERE id=? AND institution_id=? AND community_id=?",examId,institutionId,cid);
        requireReadSection(actor,institutionId,num(exam,"section_id"),num(exam,"academic_year_id"));
        return jdbc.queryForList("""
                SELECT a.*,s.admission_number,s.given_name,s.family_name
                FROM manacommunity.education_exam_seating_allocations a
                JOIN manacommunity.education_students s ON s.id=a.student_id
                WHERE a.examination_id=? AND a.institution_id=? AND a.community_id=?
                ORDER BY a.room_number,a.seat_number
                """,examId,institutionId,cid);
    }

    /** Generates a printable PDF Examination Seating Plan (V632). */
    @Transactional(readOnly=true)
    public byte[] seatingChartPdf(UserPrincipal actor,long institutionId,long examId) {
        long cid=community(actor);requireAdminOrTeacher(actor,institutionId);
        Map<String,Object> exam=one("""
                SELECT e.*,c.name AS course_name,s.name AS section_name,i.name AS institution_name
                FROM manacommunity.education_examinations e
                JOIN manacommunity.education_courses c ON c.id=e.course_id
                JOIN manacommunity.education_sections s ON s.id=e.section_id
                JOIN manacommunity.education_institutions i ON i.id=e.institution_id
                WHERE e.id=? AND e.institution_id=? AND e.community_id=?
                """,examId,institutionId,cid);
        List<Map<String,Object>> rows=seatingAllocations(actor,institutionId,examId);
        List<String> lines=new ArrayList<>();
        lines.add("Institution: "+Objects.toString(exam.get("institution_name"),""));
        lines.add("Course: "+Objects.toString(exam.get("course_name"),"")+"  |  Section: "+Objects.toString(exam.get("section_name"),""));
        lines.add("Date: "+Objects.toString(exam.get("exam_date"),"")+"  |  Total Seated: "+rows.size());
        lines.add("----------------------------------------------------------------------");
        lines.add("Room | Seat | Roll Label | Candidate");
        for(Map<String,Object> r:rows) {
            String name=(Objects.toString(r.get("given_name"),"")+" "+Objects.toString(r.get("family_name"),"")).trim();
            lines.add(Objects.toString(r.get("room_number"),"")+" | "+Objects.toString(r.get("seat_number"),"")+" | "+Objects.toString(r.get("roll_label"),"")+" | "+name);
        }
        return EducationPdfRenderer.renderDocument(
                "EXAMINATION SEATING CHART",
                Objects.toString(exam.get("title"),"Exam #"+examId),
                lines,
                "Mana Community Education Exam Cell"
        );
    }

    /** Batch OMR / objective bubble-sheet evaluation that scores responses and upserts exam marks (V632). */
    @Transactional
    public Map<String,Object> evaluateOmrBatch(UserPrincipal actor,long institutionId,long examId,Map<String,Object> body) {
        long cid=community(actor);
        Map<String,Object> exam=one("SELECT * FROM manacommunity.education_examinations WHERE id=? AND institution_id=? AND community_id=?",examId,institutionId,cid);
        if("CANCELLED".equals(exam.get("status"))) throw bad("Cannot evaluate OMR sheets for a cancelled examination");
        long sectionId=num(exam,"section_id"), yearId=num(exam,"academic_year_id"), courseId=num(exam,"course_id");
        requireManageSection(actor,institutionId,sectionId,yearId,courseId);
        double maximum=((Number)exam.get("maximum_score")).doubleValue();

        Map<String,String> keyMap=new LinkedHashMap<>();
        if(body.get("answerKey") instanceof Map<?,?> rawKeys) {
            for(Map.Entry<?,?> e:rawKeys.entrySet()) {
                if(e.getKey()!=null&&e.getValue()!=null&&!e.getValue().toString().isBlank()) {
                    keyMap.put(e.getKey().toString().trim(),e.getValue().toString().trim().toUpperCase(Locale.ROOT));
                }
            }
        }
        if(keyMap.isEmpty()||Boolean.TRUE.equals(body.get("useQuestionBank"))) {
            List<Map<String,Object>> bank=jdbc.queryForList(
                    "SELECT id,answer_key FROM manacommunity.education_question_bank WHERE institution_id=? AND community_id=? AND course_id=? AND active=true AND question_type IN ('MULTIPLE_CHOICE','TRUE_FALSE') AND answer_key IS NOT NULL ORDER BY id LIMIT 100",
                    institutionId,cid,courseId);
            int qIdx=1;
            for(Map<String,Object> q:bank) {
                String ans=Objects.toString(q.get("answer_key"),"").trim().toUpperCase(Locale.ROOT);
                if(!ans.isBlank()) {
                    keyMap.putIfAbsent(String.valueOf(qIdx),ans);
                    keyMap.putIfAbsent(String.valueOf(q.get("id")),ans);
                }
                qIdx++;
            }
        }
        if(keyMap.isEmpty()) throw bad("Provide answerKey or active objective questions in question bank");
        if(!(body.get("sheets") instanceof List<?> rawSheets)||rawSheets.isEmpty()) throw bad("sheets array is required");

        double marksPerCorrect=body.get("marksPerCorrect") instanceof Number n?n.doubleValue():1.0;
        double negativeMarks=body.get("negativeMarks") instanceof Number n?Math.max(0.0,n.doubleValue()):0.0;
        String scaleName=Objects.toString(exam.get("grading_scale_name"),null);

        List<Map<String,Object>> evaluated=new ArrayList<>();
        for(Object item:rawSheets) {
            if(!(item instanceof Map<?,?> sheet)) throw bad("Each OMR sheet must be an object");
            Object sidObj=sheet.get("studentId");
            if(!(sidObj instanceof Number sn)) throw bad("Each OMR sheet requires numeric studentId");
            long studentId=sn.longValue();
            one("SELECT id FROM manacommunity.education_student_enrollments WHERE student_id=? AND institution_id=? AND community_id=? AND section_id=? AND academic_year_id=?",
                    studentId,institutionId,cid,sectionId,yearId);

            int correct=0,wrong=0,unanswered=0;
            Map<?,?> responses=sheet.get("responses") instanceof Map<?,?> r?r:Map.of();
            for(Map.Entry<String,String> k:keyMap.entrySet()) {
                Object given=responses.get(k.getKey());
                if(given==null||given.toString().isBlank()) { unanswered++; continue; }
                if(k.getValue().equalsIgnoreCase(given.toString().trim())) correct++;
                else wrong++;
            }
            double rawScore=Math.max(0.0,Math.min(maximum,(correct*marksPerCorrect)-(wrong*negativeMarks)));
            double roundedScore=Math.round(rawScore*100.0)/100.0;
            String grade=gradeFor(institutionId,cid,scaleName,maximum,roundedScore);
            String remarks=String.format("OMR %d/%d correct (%d wrong, %d blank)",correct,keyMap.size(),wrong,unanswered);
            Long markId=jdbc.queryForObject(
                    "INSERT INTO manacommunity.education_exam_marks(institution_id,community_id,examination_id,student_id,score,grade,remarks,graded_by) VALUES (?,?,?,?,?,?,?,?) ON CONFLICT (examination_id,student_id) DO UPDATE SET score=EXCLUDED.score,grade=EXCLUDED.grade,remarks=EXCLUDED.remarks,graded_by=EXCLUDED.graded_by,graded_at=NOW() RETURNING id",
                    Long.class,institutionId,cid,examId,studentId,roundedScore,grade,remarks,user(actor));
            evaluated.add(Map.of("markId",markId,"studentId",studentId,"correct",correct,"wrong",wrong,"unanswered",unanswered,"score",roundedScore,"grade",grade==null?"":grade));
        }
        return Map.of("examinationId",examId,"totalQuestionsScored",keyMap.size(),"evaluatedCount",evaluated.size(),"results",evaluated);
    }

    /** Generates an AI or structured progress narrative explaining a student's report card to guardians (V632). */
    @Transactional
    @SuppressWarnings("unchecked")
    public Map<String,Object> explainReportCard(UserPrincipal actor,long institutionId,long studentId,long reportId,Map<String,Object> body) {
        Map<String,Object> rc=exportReportCard(actor,institutionId,studentId,reportId);
        String studentName=(Objects.toString(rc.get("given_name"),"")+" "+Objects.toString(rc.get("family_name"),"")).trim();
        Map<String,Object> snapshot=Map.of();
        try {
            Object rawSnap=rc.get("snapshot_json")!=null?rc.get("snapshot_json"):rc.get("snapshot");
            if(rawSnap!=null&&!rawSnap.toString().isBlank()) {
                snapshot=mapper.readValue(rawSnap.toString(),new com.fasterxml.jackson.core.type.TypeReference<Map<String,Object>>(){});
            }
        } catch(Exception ignored) {}

        Map<String,Object> att=snapshot.get("attendance") instanceof Map<?,?> m?(Map<String,Object>)m:Map.of();
        long totalDays=att.get("total") instanceof Number n?n.longValue():0;
        long presentDays=att.get("present") instanceof Number n?n.longValue():0;
        double attPct=totalDays>0?Math.round((presentDays*1000.0/totalDays))/10.0:0.0;

        List<Map<String,Object>> exams=snapshot.get("examinations") instanceof List<?> l?(List<Map<String,Object>>)l:List.of();
        double sumPct=0; int gradedCount=0;
        String topCourse="General Academics"; double topPct=-1;
        String focusCourse=""; double lowPct=101;
        for(Map<String,Object> e:exams) {
            double sc=e.get("score") instanceof Number n?n.doubleValue():0;
            double mx=e.get("maximum_score") instanceof Number n?n.doubleValue():0;
            if(mx>0) {
                double pct=sc*100.0/mx;
                sumPct+=pct; gradedCount++;
                String course=Objects.toString(e.get("course"),Objects.toString(e.get("title"),"Subject"));
                if(pct>topPct){topPct=pct;topCourse=course;}
                if(pct<lowPct){lowPct=pct;focusCourse=course;}
            }
        }
        double avgPct=gradedCount>0?Math.round((sumPct*10.0/gradedCount))/10.0:0.0;

        String mode="TEMPLATE_SUMMARY";
        String narrative=String.format(
                "%s (%s): Attendance is %.1f%% (%d of %d recorded days present). Across %d evaluated exam(s), average score is %.1f%%. Strongest performance: %s%s.",
                studentName.isBlank()?"Student #"+studentId:studentName,
                Objects.toString(rc.get("term"),"Term"),
                attPct,presentDays,totalDays,gradedCount,avgPct,
                topCourse,
                !focusCourse.isBlank()&&lowPct<75.0?String.format("; recommended focus area: %s (%.1f%%)",focusCourse,lowPct):""
        );

        org.springframework.ai.chat.client.ChatClient client=chatClients==null?null:chatClients.getIfAvailable();
        if(client!=null) {
            try {
                String prompt="Explain this student report card clearly and encouragingly for a parent in 3-4 sentences (strengths, attendance, areas to support). Data: "+narrative+" Snapshot: "+Objects.toString(rc.get("snapshot_json"),"");
                String aiText=client.prompt().user(prompt).call().content();
                if(aiText!=null&&!aiText.isBlank()) { narrative=aiText.trim(); mode="AI_GENERATED"; }
            } catch(Exception ignored) {}
        }

        boolean notified=false;
        if(body!=null&&Boolean.TRUE.equals(body.get("notifyParents"))&&isStaff(actor,institutionId)&&dashboard!=null) {
            dashboard.notifyParents(institutionId,community(actor),studentId,"REPORT_CARD_EXPLAINER","Progress Summary: "+Objects.toString(rc.get("term"),"Report Card"),narrative,"REPORT_CARD",reportId);
            notified=true;
        }
        return Map.of(
                "reportId",reportId,
                "studentId",studentId,
                "generationMode",mode,
                "narrative",narrative,
                "attendancePercent",attPct,
                "averageExamPercent",avgPct,
                "topSubject",topCourse,
                "focusSubject",focusCourse,
                "notifiedParents",notified
        );
    }

    private String gradeFor(long institutionId,long cid,String scaleName,double maximum,double score){if(scaleName==null||scaleName.isBlank())return null;double percent=maximum==0?0:score*100.0/maximum;try{return jdbc.queryForObject("SELECT grade FROM manacommunity.education_grading_scales WHERE institution_id=? AND community_id=? AND name=? AND minimum_percent<=? AND (maximum_percent>? OR (maximum_percent=100 AND ?=100)) ORDER BY minimum_percent DESC LIMIT 1",String.class,institutionId,cid,scaleName,percent,percent,percent);}catch(Exception ignored){return null;}}
    private Map<String,Object> reportCard(long id,long cid){Map<String,Object>m=one("SELECT id,student_id,academic_year_id,term,status,snapshot::text AS snapshot,generated_at,published_at FROM manacommunity.education_report_cards WHERE id=? AND community_id=?",id,cid);return m;}
    private void requireManageSection(UserPrincipal p,long institutionId,long section,long year,long course){if(superAdmin(p))return;String role=memberRole(p,institutionId);if(Set.of("OWNER","ADMIN","PRINCIPAL").contains(role))return;if(!"TEACHER".equals(role))throw forbidden("Institution administrator or assigned teacher role is required");Integer n=jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_teacher_allocations WHERE institution_id=? AND community_id=? AND section_id=? AND academic_year_id=? AND course_id=? AND teacher_user_id=? AND active=true",Integer.class,institutionId,community(p),section,year,course,user(p));if(n==null||n==0)throw forbidden("Teacher is not assigned to this section and course");}
    private void requireReadSection(UserPrincipal p,long institutionId,long section,Long year){if(superAdmin(p))return;if(isGuardianOfSection(p,section,year))return;String role=memberRole(p,institutionId);if(Set.of("OWNER","ADMIN","PRINCIPAL","FINANCE_OFFICER","TRANSPORT_MANAGER","LIBRARIAN","WARDEN","STAFF").contains(role))return;if("TEACHER".equals(role)){if(year==null){Integer n=jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_teacher_allocations WHERE institution_id=? AND community_id=? AND section_id=? AND teacher_user_id=? AND active=true",Integer.class,institutionId,community(p),section,user(p));if(n!=null&&n>0)return;}else {Integer n=jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_teacher_allocations WHERE institution_id=? AND community_id=? AND section_id=? AND academic_year_id=? AND teacher_user_id=? AND active=true",Integer.class,institutionId,community(p),section,year,user(p));if(n!=null&&n>0)return;}}throw forbidden("You cannot access this section's academic operations");}
    private boolean isGuardianOfSection(UserPrincipal p,long section,Long year){String sql="SELECT COUNT(*) FROM manacommunity.education_student_guardians g JOIN manacommunity.education_student_enrollments e ON e.student_id=g.student_id AND e.community_id=g.community_id WHERE g.guardian_user_id=? AND g.community_id=? AND g.status='ACTIVE' AND g.portal_access=true AND e.section_id=? AND e.status='ACTIVE'";Integer n=year==null?jdbc.queryForObject(sql,Integer.class,user(p),community(p),section):jdbc.queryForObject(sql+" AND e.academic_year_id=?",Integer.class,user(p),community(p),section,year);return n!=null&&n>0;}
    private boolean isGuardian(UserPrincipal p,long student,long cid){Integer n=jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_student_guardians WHERE student_id=? AND community_id=? AND guardian_user_id=? AND status='ACTIVE' AND portal_access=true",Integer.class,student,cid,user(p));return n!=null&&n>0;}
    private boolean isStaff(UserPrincipal p,long institutionId){if(superAdmin(p))return true;String role=memberRole(p,institutionId);return Set.of("OWNER","ADMIN","PRINCIPAL","TEACHER","FINANCE_OFFICER","TRANSPORT_MANAGER","LIBRARIAN","WARDEN","STAFF").contains(role);}
    private boolean isAdmin(UserPrincipal p,long institutionId){if(superAdmin(p))return true;return Set.of("OWNER","ADMIN","PRINCIPAL").contains(memberRole(p,institutionId));}
    private void requireAdmin(UserPrincipal p,long institutionId){if(superAdmin(p))return;String role=memberRole(p,institutionId);if(!Set.of("OWNER","ADMIN","PRINCIPAL").contains(role))throw forbidden("Institution administrator role is required");}
    private void requireAdminOrTeacher(UserPrincipal p,long institutionId){if(superAdmin(p))return;String role=memberRole(p,institutionId);if(!Set.of("OWNER","ADMIN","PRINCIPAL","TEACHER").contains(role))throw forbidden("Administrator or teacher membership is required");}
    private void requireTeacherAllocation(long institutionId,long cid,long section,long year,long course,long teacher){Integer n=jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_teacher_allocations WHERE institution_id=? AND community_id=? AND section_id=? AND academic_year_id=? AND course_id=? AND teacher_user_id=? AND active=true",Integer.class,institutionId,cid,section,year,course,teacher);if(n==null||n==0)throw bad("Teacher must be allocated to this section and course first");}
    private void validateScale(long institutionId,long cid,Object raw){if(raw==null||raw.toString().isBlank())return;Integer n=jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_grading_scales WHERE institution_id=? AND community_id=? AND name=?",Integer.class,institutionId,cid,raw.toString());if(n==null||n==0)throw bad("gradingScaleName was not found");}
    private String memberRole(UserPrincipal p,long institutionId){try{return jdbc.queryForObject("SELECT role FROM manacommunity.education_institution_members WHERE institution_id=? AND community_id=? AND user_id=? AND status='ACTIVE'",String.class,institutionId,community(p),user(p));}catch(Exception e){throw forbidden("Active institution membership is required");}}
    private boolean isTeacher(long institutionId,long cid,long teacher){Integer n=jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_institution_members WHERE institution_id=? AND community_id=? AND user_id=? AND role='TEACHER' AND status='ACTIVE'",Integer.class,institutionId,cid,teacher);return n!=null&&n>0;}
    private boolean superAdmin(UserPrincipal p){return p!=null&&p.getAuthorities()!=null&&p.getAuthorities().stream().anyMatch(a->Set.of("ROLE_SUPER_ADMIN","SUPER_ADMIN").contains(a.getAuthority().toUpperCase(Locale.ROOT)));}
    private long community(UserPrincipal p){if(p==null||p.getCommunityId()==null)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Active community context is required");return p.getCommunityId();}
    private long user(UserPrincipal p){if(p==null||p.getId()==null)throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Authentication required");return p.getId();}
    private Map<String,Object> one(String sql,Object...args){try{return jdbc.queryForMap(sql,args);}catch(org.springframework.dao.EmptyResultDataAccessException e){throw notFound("Education record not found");}}
    private long num(Map<String,Object>b,String key){Object x=b.get(key);if(!(x instanceof Number n))throw bad(key+" is required and must be numeric");return n.longValue();}
    private int integer(Map<String,Object>b,String key){return (int)num(b,key);}
    private double decimal(Map<String,Object>b,String key){Object v=b.get(key);if(!(v instanceof Number n))throw bad(key+" is required and must be numeric");return n.doubleValue();}
    private String required(Map<String,Object>b,String key){Object v=b.get(key);if(v==null||v.toString().isBlank())throw bad(key+" is required");return v.toString().trim();}
    private String value(Map<String,Object>b,String key,String fallback){Object v=b.get(key);return v==null||v.toString().isBlank()?fallback:v.toString().trim();}
    private Date date(Map<String,Object>b,String key){Date d=optionalDate(b,key);if(d==null)throw bad(key+" is required");return d;}
    private Date optionalDate(Map<String,Object>b,String key){Object v=b.get(key);if(v==null||v.toString().isBlank())return null;try{return Date.valueOf(LocalDate.parse(v.toString()));}catch(Exception e){throw bad(key+" must be YYYY-MM-DD");}}
    private Time time(Map<String,Object>b,String key){Time t=optionalTime(b,key);if(t==null)throw bad(key+" is required");return t;}
    private Time optionalTime(Map<String,Object>b,String key){Object v=b.get(key);if(v==null||v.toString().isBlank())return null;try{return Time.valueOf(LocalTime.parse(v.toString()));}catch(Exception e){throw bad(key+" must be an ISO local time");}}
    private Timestamp timestamp(Map<String,Object>b,String key){try{return Timestamp.from(OffsetDateTime.parse(required(b,key)).toInstant());}catch(Exception e){throw bad(key+" must be an ISO-8601 timestamp with offset");}}
    private Timestamp optionalTimestamp(Map<String,Object>b,String key){return b.get(key)==null?null:timestamp(b,key);}
    private Instant asInstant(Object value){if(value instanceof Timestamp t)return t.toInstant();if(value instanceof OffsetDateTime t)return t.toInstant();if(value instanceof java.util.Date t)return t.toInstant();return OffsetDateTime.parse(value.toString()).toInstant();}
    private UUID uuid(Object value){try{return UUID.fromString(value.toString());}catch(Exception e){throw bad("mediaId must be a UUID");}}
    private String json(Object value){try{return mapper.writeValueAsString(value);}catch(JsonProcessingException e){throw bad("Invalid JSON content");}}
    private String sha256(String value){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException("SHA-256 unavailable",e);}}
    private ResponseStatusException bad(String message){return new ResponseStatusException(HttpStatus.BAD_REQUEST,message);}
    private ResponseStatusException forbidden(String message){return new ResponseStatusException(HttpStatus.FORBIDDEN,message);}
    private ResponseStatusException notFound(String message){return new ResponseStatusException(HttpStatus.NOT_FOUND,message);}
}
