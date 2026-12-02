package com.manacommunity.api.education.service;

import com.manacommunity.api.media.entity.MediaModule;
import com.manacommunity.api.media.repository.MediaRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.util.*;

/** Mana-owned alumni and placement workflows. */
@Service
@RequiredArgsConstructor
public class EducationCareerService {
    private final JdbcTemplate jdbc;
    private final MediaRepository media;

    @Transactional public Map<String,Object> linkStudentAccount(UserPrincipal a,long institution,long student,Map<String,Object>b){Scope s=admin(a,institution);one("SELECT id FROM manacommunity.education_students WHERE id=? AND institution_id=? AND community_id=?",student,institution,s.c);long user=num(b,"userId");Integer sameCommunity=jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.app_user WHERE id=? AND community_id=?",Integer.class,user,s.c);if(sameCommunity==null||sameCommunity==0)throw bad("Student account must belong to this community");jdbc.update("INSERT INTO manacommunity.education_student_accounts(institution_id,community_id,student_id,user_id,linked_by) VALUES (?,?,?,?,?) ON CONFLICT(institution_id,student_id) DO UPDATE SET user_id=EXCLUDED.user_id,linked_by=EXCLUDED.linked_by,linked_at=NOW()",institution,s.c,student,user,s.u);return one("SELECT id,institution_id,student_id,user_id,linked_at FROM manacommunity.education_student_accounts WHERE institution_id=? AND student_id=?",institution,student);}
    @Transactional public Map<String,Object> addAlumnus(UserPrincipal a,long institution,long student,Map<String,Object>b){Scope s=admin(a,institution);one("SELECT * FROM manacommunity.education_students WHERE id=? AND institution_id=? AND community_id=? AND status='GRADUATED'",student,institution,s.c);int year=integer(b,"graduationYear");if(year<1900||year>2200)throw bad("Invalid graduationYear");Long user=null;try{user=jdbc.queryForObject("SELECT user_id FROM manacommunity.education_student_accounts WHERE institution_id=? AND community_id=? AND student_id=?",Long.class,institution,s.c,student);}catch(org.springframework.dao.EmptyResultDataAccessException ignored){}long id=insert("INSERT INTO manacommunity.education_alumni_profiles(institution_id,community_id,student_id,alumni_user_id,graduation_year,qualification,course_name,current_organization,current_title,bio,visibility,available_to_mentor,created_by) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?) RETURNING id",institution,s.c,student,user,year,b.get("qualification"),b.get("courseName"),b.get("currentOrganization"),b.get("currentTitle"),b.get("bio"),value(b,"visibility","INSTITUTION"),Boolean.TRUE.equals(b.get("availableToMentor")),s.u);return one("SELECT p.*,s.given_name,s.family_name FROM manacommunity.education_alumni_profiles p JOIN manacommunity.education_students s ON s.id=p.student_id WHERE p.id=?",id);}
    @Transactional public Map<String,Object> updateAlumniProfile(UserPrincipal a,long profile,Map<String,Object>b){Scope s=identity(a);Map<String,Object>p=one("SELECT * FROM manacommunity.education_alumni_profiles WHERE id=? AND community_id=? AND status='ACTIVE' FOR UPDATE",profile,s.c);if(!Objects.equals(p.get("alumni_user_id"),s.u))throw forbidden("Only the linked alumnus can update this profile");String visibility=value(b,"visibility",p.get("visibility").toString());if(!Set.of("PRIVATE","INSTITUTION","NETWORK").contains(visibility))throw bad("Invalid alumni visibility");jdbc.update("UPDATE manacommunity.education_alumni_profiles SET current_organization=?,current_title=?,bio=?,visibility=?,available_to_mentor=?,updated_at=NOW() WHERE id=?",b.getOrDefault("currentOrganization",p.get("current_organization")),b.getOrDefault("currentTitle",p.get("current_title")),b.getOrDefault("bio",p.get("bio")),visibility,b.containsKey("availableToMentor")?Boolean.TRUE.equals(b.get("availableToMentor")):p.get("available_to_mentor"),profile);return one("SELECT * FROM manacommunity.education_alumni_profiles WHERE id=?",profile);}
    @Transactional(readOnly=true) public List<Map<String,Object>> alumni(UserPrincipal a,long institution){Scope s=member(a,institution);return jdbc.queryForList("SELECT p.id,p.graduation_year,p.qualification,p.course_name,p.current_organization,p.current_title,p.bio,p.available_to_mentor,s.given_name,s.family_name FROM manacommunity.education_alumni_profiles p JOIN manacommunity.education_students s ON s.id=p.student_id AND s.community_id=p.community_id WHERE p.institution_id=? AND p.community_id=? AND p.status='ACTIVE' AND p.visibility IN ('INSTITUTION','NETWORK') ORDER BY p.graduation_year DESC,s.family_name,s.given_name",institution,s.c);}
    @Transactional(readOnly=true) public List<Map<String,Object>> network(UserPrincipal a){identity(a);return jdbc.queryForList("SELECT * FROM manacommunity.education_public_alumni_network()");}
    @Transactional public Map<String,Object> connectAlumni(UserPrincipal a,long recipient,Map<String,Object>b){Scope s=identity(a);Map<String,Object>from=one("SELECT * FROM manacommunity.education_alumni_profiles WHERE alumni_user_id=? AND community_id=? AND status='ACTIVE'",s.u,s.c);Map<String,Object>to=one("SELECT * FROM manacommunity.education_alumni_profiles WHERE id=? AND status='ACTIVE' AND visibility='NETWORK'",recipient);if(Objects.equals(from.get("id"),to.get("id")))throw bad("Cannot connect to your own profile");long id=insert("INSERT INTO manacommunity.education_alumni_connections(institution_id,community_id,requester_alumni_id,recipient_alumni_id,message) VALUES (?,?,?,?,?) ON CONFLICT(requester_alumni_id,recipient_alumni_id) DO UPDATE SET message=EXCLUDED.message,status='PENDING',created_at=NOW() RETURNING id",from.get("institution_id"),s.c,from.get("id"),recipient,b.get("message"));return one("SELECT * FROM manacommunity.education_alumni_connections WHERE id=?",id);}
    @Transactional public Map<String,Object> reviewConnection(UserPrincipal a,long connection,String status){Scope s=identity(a);if(!Set.of("ACCEPTED","DECLINED").contains(status))throw bad("Invalid connection response");int n=jdbc.update("UPDATE manacommunity.education_alumni_connections c SET status=?,reviewed_at=NOW() FROM manacommunity.education_alumni_profiles p WHERE c.id=? AND c.recipient_alumni_id=p.id AND p.alumni_user_id=? AND c.status='PENDING'",status,connection,s.u);if(n==0)throw forbidden("Pending alumni connection for the current user was not found");return one("SELECT * FROM manacommunity.education_alumni_connections WHERE id=?",connection);}

    @Transactional public Map<String,Object> createEmployer(UserPrincipal a,long institution,Map<String,Object>b){Scope s=admin(a,institution);long id=insert("INSERT INTO manacommunity.education_placement_employers(institution_id,community_id,name,website,contact_name,contact_email,created_by) VALUES (?,?,?,?,?,?,?) RETURNING id",institution,s.c,req(b,"name"),b.get("website"),b.get("contactName"),b.get("contactEmail"),s.u);return one("SELECT * FROM manacommunity.education_placement_employers WHERE id=?",id);}
    @Transactional public Map<String,Object> createJob(UserPrincipal a,long institution,Map<String,Object>b){Scope s=admin(a,institution);long employer=num(b,"employerId");one("SELECT id FROM manacommunity.education_placement_employers WHERE id=? AND institution_id=? AND community_id=? AND status='ACTIVE'",employer,institution,s.c);LocalDate deadline=date(b,"applicationDeadline");BigDecimal min=optionalDecimal(b,"salaryMin"),max=optionalDecimal(b,"salaryMax");if(min!=null&&max!=null&&max.compareTo(min)<0)throw bad("salaryMax must be at least salaryMin");long id=insert("INSERT INTO manacommunity.education_placement_jobs(institution_id,community_id,employer_id,title,description,location,employment_type,minimum_qualification,salary_min,salary_max,application_deadline,created_by) VALUES (?,?,?,?,?,?,?,?,?,?,?,?) RETURNING id",institution,s.c,employer,req(b,"title"),req(b,"description"),b.get("location"),value(b,"employmentType","FULL_TIME"),b.get("minimumQualification"),min,max,deadline,s.u);return one("SELECT * FROM manacommunity.education_placement_jobs WHERE id=?",id);}
    @Transactional public Map<String,Object> jobStatus(UserPrincipal a,long institution,long job,String status){Scope s=admin(a,institution);status=status.toUpperCase(Locale.ROOT);if(!Set.of("PUBLISHED","CLOSED","CANCELLED").contains(status))throw bad("Invalid job status");if("PUBLISHED".equals(status)&&jdbc.queryForObject("SELECT application_deadline<CURRENT_DATE FROM manacommunity.education_placement_jobs WHERE id=? AND institution_id=? AND community_id=?",Boolean.class,job,institution,s.c))throw bad("Expired job cannot be published");int n=jdbc.update("UPDATE manacommunity.education_placement_jobs SET status=?,updated_at=NOW() WHERE id=? AND institution_id=? AND community_id=?",status,job,institution,s.c);if(n==0)throw missing();return one("SELECT * FROM manacommunity.education_placement_jobs WHERE id=?",job);}
    @Transactional(readOnly=true) public List<Map<String,Object>> jobs(UserPrincipal a,long institution){Scope s=member(a,institution);return jdbc.queryForList("SELECT j.*,e.name AS employer_name FROM manacommunity.education_placement_jobs j JOIN manacommunity.education_placement_employers e ON e.id=j.employer_id WHERE j.institution_id=? AND j.community_id=? AND j.status='PUBLISHED' AND j.application_deadline>=CURRENT_DATE ORDER BY j.application_deadline",institution,s.c);}
    @Transactional public Map<String,Object> apply(UserPrincipal a,long institution,long job,long student,Map<String,Object>b){Scope s=identity(a);one("SELECT * FROM manacommunity.education_placement_jobs WHERE id=? AND institution_id=? AND community_id=? AND status='PUBLISHED' AND application_deadline>=CURRENT_DATE",job,institution,s.c);if(!guardianAccess(a,institution,student,s.c))throw forbidden("Active guardian or student account access is required");String studentStatus=one("SELECT status FROM manacommunity.education_students WHERE id=? AND institution_id=? AND community_id=?",student,institution,s.c).get("status").toString();if(!Set.of("ADMITTED","GRADUATED").contains(studentStatus))throw bad("Placement applications require an admitted or graduated student");UUID resume=null;if(b.get("resumeMediaId")!=null){try{resume=UUID.fromString(b.get("resumeMediaId").toString());}catch(Exception e){throw bad("resumeMediaId must be a UUID");}var file=media.findByExternalIdInAndDeletedFalse(List.of(resume));if(file.size()!=1||file.get(0).getCommunityId()==null||!file.get(0).getCommunityId().equals(s.c)||file.get(0).getModule()!=MediaModule.EDUCATION||!Long.toString(institution).equals(file.get(0).getModuleId())||!Objects.equals(file.get(0).getUploadedBy(),s.u))throw bad("Resume must be your uploaded education file");}long id=insert("INSERT INTO manacommunity.education_placement_applications(institution_id,community_id,job_id,student_id,cover_note,resume_media_id) VALUES (?,?,?,?,?,?) RETURNING id",institution,s.c,job,student,b.get("coverNote"),resume);history(institution,s.c,id,null,"APPLIED",null,s.u);return one("SELECT * FROM manacommunity.education_placement_applications WHERE id=?",id);}
    @Transactional(readOnly=true) public List<Map<String,Object>> myApplications(UserPrincipal a,long institution,long student){Scope s=identity(a);if(!guardianAccess(a,institution,student,s.c))throw forbidden("Active guardian or student account access is required");return jdbc.queryForList("SELECT a.*,j.title AS job_title,e.name AS employer_name FROM manacommunity.education_placement_applications a JOIN manacommunity.education_placement_jobs j ON j.id=a.job_id JOIN manacommunity.education_placement_employers e ON e.id=j.employer_id WHERE a.institution_id=? AND a.community_id=? AND a.student_id=? ORDER BY a.applied_at DESC",institution,s.c,student);}
    @Transactional public Map<String,Object> applicationStatus(UserPrincipal a,long institution,long app,String status,Map<String,Object>b){Scope s=admin(a,institution);status=status.toUpperCase(Locale.ROOT);if(!Set.of("SHORTLISTED","INTERVIEW","OFFERED","ACCEPTED","REJECTED").contains(status))throw bad("Invalid application status");Map<String,Object>x=one("SELECT * FROM manacommunity.education_placement_applications WHERE id=? AND institution_id=? AND community_id=? FOR UPDATE",app,institution,s.c);String old=String.valueOf(x.get("status"));jdbc.update("UPDATE manacommunity.education_placement_applications SET status=?,updated_at=NOW() WHERE id=?",status,app);history(institution,s.c,app,old,status,(String)b.get("note"),s.u);return one("SELECT * FROM manacommunity.education_placement_applications WHERE id=?",app);}
    @Transactional(readOnly=true) public List<Map<String,Object>> applications(UserPrincipal a,long institution,long job){Scope s=admin(a,institution);one("SELECT id FROM manacommunity.education_placement_jobs WHERE id=? AND institution_id=? AND community_id=?",job,institution,s.c);return jdbc.queryForList("SELECT a.*,s.admission_number,s.given_name,s.family_name FROM manacommunity.education_placement_applications a JOIN manacommunity.education_students s ON s.id=a.student_id WHERE a.job_id=? AND a.institution_id=? AND a.community_id=? ORDER BY a.applied_at",job,institution,s.c);}
    @Transactional(readOnly=true) public Map<String,Object> overview(UserPrincipal a,long institution){Scope s=admin(a,institution);Map<String,Object> students=one("SELECT COUNT(*) FILTER(WHERE status='ADMITTED') AS admitted,COUNT(*) FILTER(WHERE status='GRADUATED') AS graduated,COUNT(*) FILTER(WHERE status='APPLIED') AS applicants FROM manacommunity.education_students WHERE institution_id=? AND community_id=?",institution,s.c);Map<String,Object>attendance=one("SELECT COUNT(*) FILTER(WHERE attendance_date=CURRENT_DATE AND status='PRESENT') AS present_today,COUNT(*) FILTER(WHERE attendance_date=CURRENT_DATE AND status='ABSENT') AS absent_today FROM manacommunity.education_attendance_records WHERE institution_id=? AND community_id=?",institution,s.c);Map<String,Object>career=one("SELECT (SELECT COUNT(*) FROM manacommunity.education_alumni_profiles WHERE institution_id=? AND community_id=? AND status='ACTIVE') AS alumni,(SELECT COUNT(*) FROM manacommunity.education_placement_jobs WHERE institution_id=? AND community_id=? AND status='PUBLISHED') AS active_jobs,(SELECT COUNT(*) FROM manacommunity.education_placement_applications WHERE institution_id=? AND community_id=?) AS applications",institution,s.c,institution,s.c,institution,s.c);Map<String,Object>fees=one("SELECT COALESCE(SUM(net_amount-paid_amount),0) AS outstanding FROM manacommunity.education_fee_invoices WHERE institution_id=? AND community_id=? AND status IN ('ISSUED','PARTIAL')",institution,s.c);return Map.of("students",students,"attendance",attendance,"career",career,"fees",fees);}

    @Transactional(readOnly=true)
    public Map<String,Object> analytics(UserPrincipal a,long institution) {
        Scope s=admin(a,institution);
        Map<String,Object> students=one("SELECT COUNT(*) AS total,COUNT(*) FILTER(WHERE status='ADMITTED') AS admitted,COUNT(*) FILTER(WHERE status='GRADUATED') AS graduated,COUNT(*) FILTER(WHERE status='APPLIED') AS applicants FROM manacommunity.education_students WHERE institution_id=? AND community_id=?",institution,s.c);
        Map<String,Object> attendance=one("SELECT COUNT(*) FILTER(WHERE attendance_date=CURRENT_DATE AND status='PRESENT') AS present_today,COUNT(*) FILTER(WHERE attendance_date=CURRENT_DATE AND status='ABSENT') AS absent_today,COUNT(*) FILTER(WHERE attendance_date>=CURRENT_DATE-30) AS records_30d,COUNT(*) FILTER(WHERE attendance_date>=CURRENT_DATE-30 AND status='PRESENT') AS present_30d FROM manacommunity.education_attendance_records WHERE institution_id=? AND community_id=?",institution,s.c);
        Map<String,Object> academics=one("SELECT (SELECT COUNT(*) FROM manacommunity.education_examinations WHERE institution_id=? AND community_id=?) AS examinations,(SELECT COUNT(*) FROM manacommunity.education_quizzes WHERE institution_id=? AND community_id=?) AS quizzes,COALESCE(AVG(CASE WHEN e.maximum_score>0 THEN m.score*100.0/e.maximum_score END),0) AS avg_exam_percent,COUNT(m.id) AS graded_marks FROM manacommunity.education_exam_marks m JOIN manacommunity.education_examinations e ON e.id=m.examination_id AND e.community_id=m.community_id WHERE m.institution_id=? AND m.community_id=?",institution,s.c,institution,s.c,institution,s.c);
        Map<String,Object> finance=one("SELECT COALESCE(SUM(net_amount),0) AS invoiced,COALESCE(SUM(paid_amount),0) AS collected,COALESCE(SUM(net_amount-paid_amount),0) AS outstanding,COUNT(*) FILTER(WHERE status IN ('ISSUED','PARTIAL')) AS open_invoices FROM manacommunity.education_fee_invoices WHERE institution_id=? AND community_id=?",institution,s.c);
        Map<String,Object> campus=one("SELECT (SELECT COUNT(*) FROM manacommunity.education_library_books WHERE institution_id=? AND community_id=?) AS library_books,(SELECT COUNT(*) FROM manacommunity.education_library_loans WHERE institution_id=? AND community_id=? AND returned_at IS NULL) AS active_loans,(SELECT COALESCE(SUM(capacity),0) FROM manacommunity.education_hostel_rooms WHERE institution_id=? AND community_id=?) AS hostel_capacity,(SELECT COUNT(*) FROM manacommunity.education_hostel_allocations WHERE institution_id=? AND community_id=? AND status='ACTIVE') AS hostel_occupied,(SELECT COUNT(*) FROM manacommunity.education_transport_routes WHERE institution_id=? AND community_id=?) AS transport_routes",institution,s.c,institution,s.c,institution,s.c,institution,s.c,institution,s.c);
        Map<String,Object> career=one("SELECT (SELECT COUNT(*) FROM manacommunity.education_alumni_profiles WHERE institution_id=? AND community_id=? AND status='ACTIVE') AS alumni,(SELECT COUNT(*) FROM manacommunity.education_placement_jobs WHERE institution_id=? AND community_id=? AND status='PUBLISHED') AS active_jobs,(SELECT COUNT(*) FROM manacommunity.education_placement_jobs WHERE institution_id=? AND community_id=? AND employment_type='INTERNSHIP' AND status='PUBLISHED') AS internships,(SELECT COUNT(*) FROM manacommunity.education_placement_applications WHERE institution_id=? AND community_id=?) AS applications",institution,s.c,institution,s.c,institution,s.c,institution,s.c);
        return Map.of("students",students,"attendance",attendance,"academics",academics,"finance",finance,"campus",campus,"career",career);
    }

    /** Time-series attendance, fee aging, exam performance, workload, retention, branch comparison & course completion trends. */
    @Transactional(readOnly=true)
    public Map<String,Object> analyticsTrends(UserPrincipal a,long institution,int days) {
        Scope s=admin(a,institution);
        int window=Math.max(7,Math.min(90,days));
        List<Map<String,Object>> attendanceDaily=jdbc.queryForList("""
                SELECT TO_CHAR(attendance_date,'YYYY-MM-DD') AS day,
                       COUNT(*) AS total,
                       COUNT(*) FILTER(WHERE status='PRESENT') AS present,
                       COUNT(*) FILTER(WHERE status='ABSENT') AS absent
                FROM manacommunity.education_attendance_records
                WHERE institution_id=? AND community_id=? AND attendance_date >= CURRENT_DATE - (? * INTERVAL '1 day')
                GROUP BY attendance_date
                ORDER BY attendance_date
                """,institution,s.c,window);
        List<Map<String,Object>> financeMonthly=jdbc.queryForList("""
                SELECT TO_CHAR(DATE_TRUNC('month',created_at),'YYYY-MM') AS month,
                       COALESCE(SUM(net_amount),0) AS invoiced,
                       COALESCE(SUM(paid_amount),0) AS collected,
                       COALESCE(SUM(net_amount-paid_amount),0) AS outstanding
                FROM manacommunity.education_fee_invoices
                WHERE institution_id=? AND community_id=?
                GROUP BY DATE_TRUNC('month',created_at)
                ORDER BY DATE_TRUNC('month',created_at) DESC
                LIMIT 6
                """,institution,s.c);
        List<Map<String,Object>> overdueAging=jdbc.queryForList("""
                SELECT CASE
                           WHEN CURRENT_DATE - i.due_date <= 30 THEN '0_30_DAYS'
                           WHEN CURRENT_DATE - i.due_date <= 60 THEN '31_60_DAYS'
                           ELSE 'OVER_60_DAYS'
                       END AS bucket,
                       COUNT(*) AS invoice_count,
                       COALESCE(SUM(fi.net_amount - fi.paid_amount),0) AS overdue_amount
                FROM manacommunity.education_fee_invoices fi
                JOIN finance_invoice i ON i.id=fi.invoice_id
                WHERE fi.institution_id=? AND fi.community_id=?
                  AND fi.status IN ('ISSUED','PARTIAL')
                  AND i.due_date < CURRENT_DATE
                GROUP BY 1
                ORDER BY 1
                """,institution,s.c);
        List<Map<String,Object>> cohortExams=jdbc.queryForList("""
                SELECT sec.id AS section_id,sec.name AS section_name,c.name AS class_name,
                       COUNT(m.id) AS graded_count,
                       COALESCE(ROUND(AVG(CASE WHEN e.maximum_score>0 THEN m.score*100.0/e.maximum_score END)::numeric,1),0) AS avg_percent
                FROM manacommunity.education_sections sec
                JOIN manacommunity.education_classes c ON c.id=sec.class_id
                LEFT JOIN manacommunity.education_examinations e ON e.section_id=sec.id AND e.institution_id=sec.institution_id AND e.community_id=sec.community_id
                LEFT JOIN manacommunity.education_exam_marks m ON m.examination_id=e.id AND m.community_id=e.community_id
                WHERE sec.institution_id=? AND sec.community_id=? AND sec.active=TRUE
                GROUP BY sec.id,sec.name,c.name
                ORDER BY avg_percent DESC,sec.name
                LIMIT 12
                """,institution,s.c);
        List<Map<String,Object>> studentPerformanceTrend=jdbc.queryForList("""
                SELECT TO_CHAR(DATE_TRUNC('month',e.exam_date),'YYYY-MM') AS month,
                       COUNT(m.id) AS graded_count,
                       COALESCE(ROUND(AVG(CASE WHEN e.maximum_score>0 THEN m.score*100.0/e.maximum_score END)::numeric,1),0) AS avg_percent
                FROM manacommunity.education_examinations e
                LEFT JOIN manacommunity.education_exam_marks m ON m.examination_id=e.id AND m.community_id=e.community_id
                WHERE e.institution_id=? AND e.community_id=? AND e.exam_date >= CURRENT_DATE - INTERVAL '180 days'
                GROUP BY DATE_TRUNC('month',e.exam_date)
                ORDER BY DATE_TRUNC('month',e.exam_date)
                """,institution,s.c);
        List<Map<String,Object>> teacherWorkload=jdbc.queryForList("""
                SELECT ta.teacher_user_id,
                       COALESCE(u.full_name,'Teacher #'||ta.teacher_user_id) AS teacher_name,
                       COUNT(DISTINCT ta.section_id) AS sections_count,
                       COUNT(DISTINCT ta.course_id) AS courses_count,
                       COUNT(DISTINCT tt.id) AS weekly_periods,
                       COUNT(DISTINCT lp.id) AS lesson_plans_count
                FROM manacommunity.education_teacher_allocations ta
                LEFT JOIN manacommunity.app_user u ON u.id=ta.teacher_user_id
                LEFT JOIN manacommunity.education_timetable_entries tt
                  ON tt.institution_id=ta.institution_id AND tt.community_id=ta.community_id
                 AND tt.teacher_user_id=ta.teacher_user_id AND tt.section_id=ta.section_id
                 AND tt.course_id=ta.course_id AND tt.active=TRUE
                LEFT JOIN manacommunity.education_lesson_plans lp
                  ON lp.institution_id=ta.institution_id AND lp.community_id=ta.community_id
                 AND lp.section_id=ta.section_id AND lp.course_id=ta.course_id
                WHERE ta.institution_id=? AND ta.community_id=? AND ta.active=TRUE
                GROUP BY ta.teacher_user_id,u.full_name
                ORDER BY weekly_periods DESC,sections_count DESC
                LIMIT 20
                """,institution,s.c);
        Map<String,Object> retentionSummary=new LinkedHashMap<>(one("""
                SELECT COUNT(*) AS total_students,
                       COUNT(*) FILTER(WHERE status='ADMITTED') AS admitted_students,
                       COUNT(*) FILTER(WHERE status='GRADUATED') AS graduated_students,
                       COUNT(*) FILTER(WHERE status IN ('WITHDRAWN','REJECTED')) AS withdrawn_or_rejected,
                       (SELECT COUNT(*) FROM manacommunity.education_student_transfers WHERE institution_id=? AND community_id=?) AS internal_transfers
                FROM manacommunity.education_students
                WHERE institution_id=? AND community_id=?
                """,institution,s.c,institution,s.c));
        long admittedCount=((Number)retentionSummary.getOrDefault("admitted_students",0)).longValue();
        long graduatedCount=((Number)retentionSummary.getOrDefault("graduated_students",0)).longValue();
        long withdrawnCount=((Number)retentionSummary.getOrDefault("withdrawn_or_rejected",0)).longValue();
        long denom=admittedCount+graduatedCount+withdrawnCount;
        double retentionRate=denom==0?100.0:Math.round(((admittedCount+graduatedCount)*1000.0)/denom)/10.0;
        retentionSummary.put("retention_rate_percent",retentionRate);
        List<Map<String,Object>> branchComparison=jdbc.queryForList("""
                SELECT b.id AS branch_id,b.code AS branch_code,b.name AS branch_name,b.city,
                       COUNT(DISTINCT st.id) FILTER(WHERE st.status='ADMITTED') AS active_students,
                       COUNT(DISTINCT ta.teacher_user_id) AS active_teachers,
                       COALESCE((SELECT SUM(fi.paid_amount) FROM manacommunity.education_fee_invoices fi
                                 JOIN manacommunity.education_students s2 ON s2.id=fi.student_id AND s2.community_id=fi.community_id
                                 WHERE s2.branch_id=b.id AND fi.institution_id=b.institution_id AND fi.community_id=b.community_id),0) AS fee_collected
                FROM manacommunity.education_branches b
                LEFT JOIN manacommunity.education_students st ON st.branch_id=b.id AND st.institution_id=b.institution_id AND st.community_id=b.community_id
                LEFT JOIN manacommunity.education_teacher_allocations ta ON ta.branch_id=b.id AND ta.institution_id=b.institution_id AND ta.community_id=b.community_id AND ta.active=TRUE
                WHERE b.institution_id=? AND b.community_id=? AND b.status='ACTIVE'
                GROUP BY b.id,b.code,b.name,b.city
                ORDER BY active_students DESC,b.name
                """,institution,s.c);
        List<Map<String,Object>> courseCompletion=jdbc.queryForList("""
                SELECT c.id AS course_id,c.code AS course_code,c.name AS course_name,
                       COUNT(DISTINCT su.id) AS syllabus_units_total,
                       COUNT(DISTINCT lp.id) AS total_lesson_plans,
                       COUNT(DISTINCT lp.id) FILTER(WHERE lp.status IN ('COMPLETED','DELIVERED','PUBLISHED')) AS completed_lesson_plans
                FROM manacommunity.education_courses c
                LEFT JOIN manacommunity.education_curricula cur ON cur.course_id=c.id AND cur.institution_id=c.institution_id AND cur.community_id=c.community_id
                LEFT JOIN manacommunity.education_syllabus_units su ON su.curriculum_id=cur.id AND su.community_id=cur.community_id
                LEFT JOIN manacommunity.education_lesson_plans lp ON lp.course_id=c.id AND lp.institution_id=c.institution_id AND lp.community_id=c.community_id
                WHERE c.institution_id=? AND c.community_id=? AND c.active=TRUE
                GROUP BY c.id,c.code,c.name
                ORDER BY completed_lesson_plans DESC,c.name
                LIMIT 20
                """,institution,s.c);
        Map<String,Object> out=new LinkedHashMap<>();
        out.put("days",window);
        out.put("attendanceDaily",attendanceDaily);
        out.put("financeMonthly",financeMonthly);
        out.put("overdueAging",overdueAging);
        out.put("cohortExams",cohortExams);
        out.put("studentPerformanceTrend",studentPerformanceTrend);
        out.put("teacherWorkload",teacherWorkload);
        out.put("retentionSummary",retentionSummary);
        out.put("branchComparison",branchComparison);
        out.put("courseCompletion",courseCompletion);
        return out;
    }

    /** Full portable JSON data export for an institution to avoid vendor lock-in, with audit logging. */
    @Transactional
    public Map<String,Object> exportInstitutionBundle(UserPrincipal a,long institution) {
        Scope s=admin(a,institution);
        Map<String,Object> inst=one("SELECT * FROM manacommunity.education_institutions WHERE id=? AND community_id=?",institution,s.c);
        List<Map<String,Object>> branches=jdbc.queryForList("SELECT * FROM manacommunity.education_branches WHERE institution_id=? AND community_id=? ORDER BY id",institution,s.c);
        List<Map<String,Object>> academicYears=jdbc.queryForList("SELECT * FROM manacommunity.education_academic_years WHERE institution_id=? AND community_id=? ORDER BY starts_on",institution,s.c);
        List<Map<String,Object>> courses=jdbc.queryForList("SELECT * FROM manacommunity.education_courses WHERE institution_id=? AND community_id=? ORDER BY id",institution,s.c);
        List<Map<String,Object>> classes=jdbc.queryForList("SELECT * FROM manacommunity.education_classes WHERE institution_id=? AND community_id=? ORDER BY id",institution,s.c);
        List<Map<String,Object>> sections=jdbc.queryForList("SELECT * FROM manacommunity.education_sections WHERE institution_id=? AND community_id=? ORDER BY id",institution,s.c);
        List<Map<String,Object>> students=jdbc.queryForList("SELECT * FROM manacommunity.education_students WHERE institution_id=? AND community_id=? ORDER BY id",institution,s.c);
        List<Map<String,Object>> guardians=jdbc.queryForList("SELECT * FROM manacommunity.education_student_guardians WHERE institution_id=? AND community_id=? ORDER BY id",institution,s.c);
        List<Map<String,Object>> enrollments=jdbc.queryForList("SELECT * FROM manacommunity.education_student_enrollments WHERE institution_id=? AND community_id=? ORDER BY id",institution,s.c);
        List<Map<String,Object>> promotions=jdbc.queryForList("SELECT * FROM manacommunity.education_student_promotions WHERE institution_id=? AND community_id=? ORDER BY id",institution,s.c);
        List<Map<String,Object>> transfers=jdbc.queryForList("SELECT * FROM manacommunity.education_student_transfers WHERE institution_id=? AND community_id=? ORDER BY id",institution,s.c);
        List<Map<String,Object>> documents=jdbc.queryForList("SELECT * FROM manacommunity.education_student_documents WHERE institution_id=? AND community_id=? ORDER BY id",institution,s.c);
        List<Map<String,Object>> attendance=jdbc.queryForList("SELECT * FROM manacommunity.education_attendance_records WHERE institution_id=? AND community_id=? ORDER BY attendance_date DESC,id",institution,s.c);
        List<Map<String,Object>> academicRecords=jdbc.queryForList("SELECT * FROM manacommunity.education_academic_records WHERE institution_id=? AND community_id=? ORDER BY id",institution,s.c);
        List<Map<String,Object>> examMarks=jdbc.queryForList("SELECT * FROM manacommunity.education_exam_marks WHERE institution_id=? AND community_id=? ORDER BY id",institution,s.c);
        List<Map<String,Object>> reportCards=jdbc.queryForList("SELECT * FROM manacommunity.education_report_cards WHERE institution_id=? AND community_id=? ORDER BY id",institution,s.c);
        List<Map<String,Object>> feeInvoices=jdbc.queryForList("SELECT * FROM manacommunity.education_fee_invoices WHERE institution_id=? AND community_id=? ORDER BY id",institution,s.c);
        List<Map<String,Object>> feePayments=jdbc.queryForList("SELECT * FROM manacommunity.education_fee_payments WHERE institution_id=? AND community_id=? ORDER BY id",institution,s.c);
        List<Map<String,Object>> alumni=jdbc.queryForList("SELECT * FROM manacommunity.education_alumni_profiles WHERE institution_id=? AND community_id=? ORDER BY id",institution,s.c);
        int totalRecords=1+branches.size()+academicYears.size()+courses.size()+classes.size()+sections.size()
                +students.size()+guardians.size()+enrollments.size()+promotions.size()+transfers.size()+documents.size()
                +attendance.size()+academicRecords.size()+examMarks.size()+reportCards.size()+feeInvoices.size()+feePayments.size()+alumni.size();
        long exportId=insert("INSERT INTO manacommunity.education_data_export_logs(institution_id,community_id,export_format,included_scopes,record_count,exported_by) VALUES (?,?,'JSON',?,?,?) RETURNING id",
                institution,s.c,"INSTITUTION,STRUCTURE,STUDENTS,LIFECYCLE,DOCUMENTS,ATTENDANCE,ACADEMICS,FINANCE,ALUMNI",totalRecords,s.u);
        Map<String,Object> bundle=new LinkedHashMap<>();
        bundle.put("exportId",exportId);
        bundle.put("schemaVersion","mana.education.portability.v1");
        bundle.put("exportedAt",java.time.OffsetDateTime.now().toString());
        bundle.put("exportedByUserId",s.u);
        bundle.put("recordCount",totalRecords);
        bundle.put("institution",inst);
        bundle.put("branches",branches);
        bundle.put("academicYears",academicYears);
        bundle.put("courses",courses);
        bundle.put("classes",classes);
        bundle.put("sections",sections);
        bundle.put("students",students);
        bundle.put("guardians",guardians);
        bundle.put("enrollments",enrollments);
        bundle.put("promotions",promotions);
        bundle.put("transfers",transfers);
        bundle.put("documents",documents);
        bundle.put("attendanceRecords",attendance);
        bundle.put("academicRecords",academicRecords);
        bundle.put("examMarks",examMarks);
        bundle.put("reportCards",reportCards);
        bundle.put("feeInvoices",feeInvoices);
        bundle.put("feePayments",feePayments);
        bundle.put("alumniProfiles",alumni);
        return bundle;
    }

    @Transactional
    public Map<String,Object> requestMentorship(UserPrincipal a,long institution,long alumniProfileId,Map<String,Object>b) {
        Scope s=identity(a);
        Map<String,Object> prof=one("SELECT * FROM manacommunity.education_alumni_profiles WHERE id=? AND institution_id=? AND community_id=? AND status='ACTIVE'",alumniProfileId,institution,s.c);
        if(!Boolean.TRUE.equals(prof.get("available_to_mentor")))throw bad("Selected alumnus is not currently available for mentorship");
        int duration=b.get("durationMinutes")==null?30:integer(b,"durationMinutes");
        if(duration<10||duration>240)throw bad("durationMinutes must be between 10 and 240");
        java.sql.Timestamp scheduledAt;
        try{scheduledAt=java.sql.Timestamp.from(java.time.OffsetDateTime.parse(req(b,"scheduledAt")).toInstant());}
        catch(Exception e){throw bad("scheduledAt must be an ISO-8601 timestamp with offset");}
        long id=insert("INSERT INTO manacommunity.education_alumni_mentorships(institution_id,community_id,mentor_alumni_id,mentee_user_id,student_id,topic,scheduled_at,duration_minutes,meeting_link,notes) VALUES (?,?,?,?,?,?,?,?,?,?) RETURNING id",
                institution,s.c,alumniProfileId,s.u,optionalLong(b,"studentId"),req(b,"topic"),scheduledAt,duration,b.get("meetingLink"),b.get("notes"));
        return one("SELECT * FROM manacommunity.education_alumni_mentorships WHERE id=?",id);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> mentorships(UserPrincipal a,long institution) {
        Scope s=identity(a);
        try {
            member(a,institution);
            return jdbc.queryForList("SELECT m.*,ap.current_organization,ap.current_title,u.full_name AS mentee_name FROM manacommunity.education_alumni_mentorships m JOIN manacommunity.education_alumni_profiles ap ON ap.id=m.mentor_alumni_id LEFT JOIN manacommunity.app_user u ON u.id=m.mentee_user_id WHERE m.institution_id=? AND m.community_id=? ORDER BY m.scheduled_at DESC",institution,s.c);
        } catch(ResponseStatusException ex) {
            return jdbc.queryForList("SELECT m.*,ap.current_organization,ap.current_title FROM manacommunity.education_alumni_mentorships m JOIN manacommunity.education_alumni_profiles ap ON ap.id=m.mentor_alumni_id WHERE m.institution_id=? AND m.community_id=? AND (m.mentee_user_id=? OR ap.alumni_user_id=?) ORDER BY m.scheduled_at DESC",institution,s.c,s.u,s.u);
        }
    }

    @Transactional
    public Map<String,Object> updateMentorshipStatus(UserPrincipal a,long institution,long mentorshipId,Map<String,Object>b) {
        Scope s=identity(a);
        String status=req(b,"status").toUpperCase(Locale.ROOT);
        if(!Set.of("CONFIRMED","COMPLETED","CANCELLED").contains(status))throw bad("Invalid mentorship status");
        Map<String,Object> m=one("SELECT m.*,ap.alumni_user_id FROM manacommunity.education_alumni_mentorships m JOIN manacommunity.education_alumni_profiles ap ON ap.id=m.mentor_alumni_id WHERE m.id=? AND m.institution_id=? AND m.community_id=?",mentorshipId,institution,s.c);
        boolean participant=Objects.equals(m.get("alumni_user_id"),s.u)||Objects.equals(m.get("mentee_user_id"),s.u);
        if(!participant) admin(a,institution);
        jdbc.update("UPDATE manacommunity.education_alumni_mentorships SET status=?,meeting_link=COALESCE(?,meeting_link) WHERE id=?",status,b.get("meetingLink"),mentorshipId);
        return one("SELECT * FROM manacommunity.education_alumni_mentorships WHERE id=?",mentorshipId);
    }

    @Transactional
    public Map<String,Object> createEndowment(UserPrincipal a,long institution,Map<String,Object>b) {
        Scope s=admin(a,institution);
        BigDecimal goal=optionalDecimal(b,"goalAmount");
        if(goal==null||goal.signum()<=0)throw bad("goalAmount must be positive");
        LocalDate closesOn=b.get("closesOn")==null?null:date(b,"closesOn");
        long id=insert("INSERT INTO manacommunity.education_endowment_campaigns(institution_id,community_id,title,description,goal_amount,currency,closes_on,created_by) VALUES (?,?,?,?,?,?,?,?) RETURNING id",
                institution,s.c,req(b,"title"),req(b,"description"),goal,value(b,"currency","INR"),closesOn==null?null:Date.valueOf(closesOn),s.u);
        return one("SELECT * FROM manacommunity.education_endowment_campaigns WHERE id=?",id);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> endowments(UserPrincipal a,long institution) {
        Scope s=member(a,institution);
        return jdbc.queryForList("SELECT * FROM manacommunity.education_endowment_campaigns WHERE institution_id=? AND community_id=? ORDER BY id DESC",institution,s.c);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> publicEndowments(UserPrincipal a) {
        identity(a);
        return jdbc.queryForList("SELECT c.*,i.name AS institution_name FROM manacommunity.education_endowment_campaigns c JOIN manacommunity.education_institutions i ON i.id=c.institution_id AND i.community_id=c.community_id WHERE c.status='ACTIVE' AND i.status='VERIFIED' ORDER BY c.id DESC");
    }

    @Transactional
    public Map<String,Object> pledgeEndowment(UserPrincipal a,long campaignId,Map<String,Object>b) {
        Scope s=identity(a);
        Map<String,Object> camp=one("SELECT c.* FROM manacommunity.education_endowment_campaigns c JOIN manacommunity.education_institutions i ON i.id=c.institution_id AND i.community_id=c.community_id WHERE c.id=? AND c.status='ACTIVE' AND i.status='VERIFIED' FOR UPDATE",campaignId);
        BigDecimal amount=optionalDecimal(b,"amount");
        if(amount==null||amount.signum()<=0)throw bad("amount must be positive");
        long id=insert("INSERT INTO manacommunity.education_endowment_pledges(institution_id,community_id,campaign_id,donor_user_id,donor_community_id,donor_name,amount,message) VALUES (?,?,?,?,?,?,?,?) RETURNING id",
                camp.get("institution_id"),camp.get("community_id"),campaignId,s.u,s.c,value(b,"donorName","Alumni Donor"),amount,b.get("message"));
        jdbc.update("UPDATE manacommunity.education_endowment_campaigns SET raised_amount=raised_amount+? WHERE id=?",amount,campaignId);
        return one("SELECT * FROM manacommunity.education_endowment_pledges WHERE id=?",id);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> endowmentPledges(UserPrincipal a,long institution,long campaignId) {
        Scope s=admin(a,institution);
        return jdbc.queryForList("SELECT * FROM manacommunity.education_endowment_pledges WHERE institution_id=? AND community_id=? AND campaign_id=? ORDER BY created_at DESC",institution,s.c,campaignId);
    }

    private void history(long i,long c,long app,String from,String to,String note,long user){jdbc.update("INSERT INTO manacommunity.education_placement_application_history(institution_id,community_id,application_id,previous_status,new_status,note,changed_by) VALUES (?,?,?,?,?,?,?)",i,c,app,from,to,note,user);}
    private boolean guardianAccess(UserPrincipal a,long i,long student,long c){Integer n=jdbc.queryForObject("SELECT (SELECT COUNT(*) FROM manacommunity.education_student_accounts WHERE institution_id=? AND community_id=? AND student_id=? AND user_id=?)+(SELECT COUNT(*) FROM manacommunity.education_student_guardians WHERE institution_id=? AND community_id=? AND student_id=? AND guardian_user_id=? AND status='ACTIVE' AND portal_access=TRUE)",Integer.class,i,c,student,a.getId(),i,c,student,a.getId());return n!=null&&n>0;}
    private Scope admin(UserPrincipal a,long i){Scope s=member(a,i);String role=one("SELECT role FROM manacommunity.education_institution_members WHERE institution_id=? AND community_id=? AND user_id=? AND status='ACTIVE'",i,s.c,s.u).get("role").toString();if(!Set.of("OWNER","ADMIN","PRINCIPAL").contains(role))throw forbidden("Institution administrator role required");return s;}
    private Scope member(UserPrincipal a,long i){Scope s=identity(a);Integer n=jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_institution_members m JOIN manacommunity.education_institutions x ON x.id=m.institution_id AND x.community_id=m.community_id WHERE m.institution_id=? AND m.community_id=? AND m.user_id=? AND m.status='ACTIVE' AND x.status='VERIFIED'",Integer.class,i,s.c,s.u);if(n==null||n==0)throw forbidden("Verified institution membership required");return s;}
    private Scope identity(UserPrincipal a){if(a==null||a.getId()==null||a.getCommunityId()==null)throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Authentication required");return new Scope(a.getCommunityId(),a.getId());}
    private Map<String,Object>one(String q,Object...p){try{return jdbc.queryForMap(q,p);}catch(org.springframework.dao.EmptyResultDataAccessException e){throw missing();}}
    private long insert(String q,Object...p){return jdbc.queryForObject(q,Long.class,p);}
    private long num(Map<String,Object>b,String k){Object x=b.get(k);if(x instanceof Number n)return n.longValue();throw bad(k+" is required");}
    private Long optionalLong(Map<String,Object>b,String k){return b.get(k)==null?null:num(b,k);}
    private int integer(Map<String,Object>b,String k){return Math.toIntExact(num(b,k));}
    private BigDecimal optionalDecimal(Map<String,Object>b,String k){if(b.get(k)==null)return null;try{return new BigDecimal(b.get(k).toString());}catch(Exception e){throw bad(k+" must be numeric");}}
    private String req(Map<String,Object>b,String k){Object x=b.get(k);if(x==null||x.toString().isBlank())throw bad(k+" is required");return x.toString().trim();}
    private String value(Map<String,Object>b,String k,String d){return b.get(k)==null?d:b.get(k).toString();}
    private LocalDate date(Map<String,Object>b,String k){try{return LocalDate.parse(req(b,k));}catch(Exception e){throw bad(k+" must be an ISO date");}}
    private ResponseStatusException bad(String m){return new ResponseStatusException(HttpStatus.BAD_REQUEST,m);}private ResponseStatusException forbidden(String m){return new ResponseStatusException(HttpStatus.FORBIDDEN,m);}private ResponseStatusException missing(){return new ResponseStatusException(HttpStatus.NOT_FOUND,"Education career record not found");}
    private record Scope(long c,long u){}
}
