package com.manacommunity.api.education.service;

import com.manacommunity.api.media.entity.MediaModule;
import com.manacommunity.api.media.repository.MediaRepository;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.stream.Collectors;

/** Tenant-scoped workflows for Mana's education administration module. */
@Service
@RequiredArgsConstructor
public class EducationAdminService {
    /** Records the catalogue role and keeps the stored primary role in step; optional so the service still works standalone in tests. */
    @Autowired(required = false)
    private com.manacommunity.api.education.security.EducationPermissionService permissionService;

    private final JdbcTemplate jdbc;
    private final CommunityRepository communities;
    private final AppUserRepository users;
    private final MediaRepository media;
    @Autowired(required = false)
    private EducationReadCache readCache;
    @Autowired(required = false)
    private EducationModuleGateService moduleGate;

    @Transactional
    public Map<String, Object> onboard(UserPrincipal actor, Map<String, Object> body) {
        long communityId = community(actor);
        Community community = communities.findById(communityId).orElseThrow(() -> notFound("Community not found"));
        String communityType = community.getType() == null ? "" : community.getType().toUpperCase(Locale.ROOT);
        if (!Set.of("SCHOOL", "COLLEGE", "UNIVERSITY", "COACHING", "PRESCHOOL").contains(communityType)) {
            throw bad("Education onboarding requires a SCHOOL, COLLEGE, UNIVERSITY, COACHING, or PRESCHOOL community");
        }
        long userId = user(actor);
        String name = required(body, "name");
        String code = required(body, "code").toUpperCase(Locale.ROOT);
        String institutionType = value(body,"institutionType","SCHOOL").toUpperCase(Locale.ROOT);
        if(!Set.of("SCHOOL","PRESCHOOL","COACHING","COLLEGE","UNIVERSITY","OTHER").contains(institutionType))throw bad("Unsupported institutionType");
        String contactName = required(body, "contactName");
        String contactEmail = required(body, "contactEmail");
        Long id = insertId("""
                INSERT INTO manacommunity.education_institutions
                (community_id,name,code,institution_type,board,registration_number,contact_name,contact_email,contact_phone,address,created_by)
                VALUES (?,?,?,?,?,?,?,?,?,?,?) RETURNING id
                """, communityId, name, code, institutionType, body.get("board"),
                body.get("registrationNumber"), contactName, contactEmail, body.get("contactPhone"), body.get("address"), userId);
        jdbc.update("INSERT INTO manacommunity.education_institution_members(institution_id,community_id,user_id,role,status,created_by) VALUES (?,?,?,'OWNER','ACTIVE',?)", id, communityId, userId, userId);
        String branchName = value(body,"primaryBranchName", name);
        String branchCode = value(body,"primaryBranchCode", "MAIN").toUpperCase(Locale.ROOT);
        jdbc.update("INSERT INTO manacommunity.education_branches(institution_id,community_id,code,name,address,city,created_by) VALUES (?,?,?,?,?,?,?)",
                id, communityId, branchCode, branchName, body.get("primaryBranchAddress"), body.get("primaryBranchCity"), userId);
        return institution(actor, id);
    }

    @Transactional(readOnly = true)
    public List<Map<String,Object>> institutions(UserPrincipal actor) {
        long communityId = community(actor);
        return jdbc.queryForList("SELECT i.*, m.role AS my_role FROM manacommunity.education_institutions i JOIN manacommunity.education_institution_members m ON m.institution_id=i.id AND m.community_id=i.community_id WHERE i.community_id=? AND m.user_id=? AND m.status='ACTIVE' ORDER BY i.created_at DESC", communityId, user(actor));
    }

    @Transactional(readOnly = true)
    public Map<String,Object> institution(UserPrincipal actor, long id) {
        Map<String,Object> row = one("SELECT * FROM manacommunity.education_institutions WHERE id=? AND community_id=?", id, community(actor));
        requireMember(actor, id, false);
        return row;
    }

    @Transactional
    public Map<String,Object> addBranch(UserPrincipal actor,long institutionId,Map<String,Object> body) {
        long cid=community(actor); requireAdmin(actor,institutionId); long uid=user(actor);
        Long id=insertId("INSERT INTO manacommunity.education_branches(institution_id,community_id,code,name,address,city,created_by) VALUES (?,?,?,?,?,?,?) RETURNING id",
                institutionId,cid,required(body,"code").toUpperCase(Locale.ROOT),required(body,"name"),body.get("address"),body.get("city"),uid);
        return one("SELECT * FROM manacommunity.education_branches WHERE id=? AND community_id=?",id,cid);
    }

    @Transactional(readOnly = true)
    public List<Map<String,Object>> list(UserPrincipal actor,long institutionId,String kind) {
        long cid=community(actor); if(Set.of("members","students","enrollments","verification").contains(kind))requireAdmin(actor,institutionId);else requireMember(actor,institutionId,false);
        if("calendar".equals(kind)&&readCache!=null)return readCache.loadCalendar(institutionId,cid);
        String table=switch(kind){case "branches"->"education_branches";case "members"->"education_institution_members";case "academic-years"->"education_academic_years";case "departments"->"education_departments";case "courses"->"education_courses";case "classes"->"education_classes";case "sections"->"education_sections";case "students"->"education_students";case "enrollments"->"education_student_enrollments";case "curricula"->"education_curricula";case "calendar"->"education_calendar_events";case "teacher-allocations"->"education_teacher_allocations";case "verification"->"education_verifications";default->throw notFound("Unknown education resource");};
        return jdbc.queryForList("SELECT * FROM manacommunity."+table+" WHERE institution_id=? AND community_id=? ORDER BY id DESC",institutionId,cid);
    }

    @Transactional
    public Map<String,Object> addMember(UserPrincipal actor,long institutionId,Map<String,Object> body) {
        long cid=community(actor); requireAdmin(actor,institutionId); long uid=number(body,"userId");
        if(users.findById(uid).filter(u->u.getCommunity()!=null&&Objects.equals(u.getCommunity().getId(),cid)).isEmpty()) throw bad("Member must belong to this community");
        String role=value(body,"role","TEACHER").toUpperCase(Locale.ROOT);
        com.manacommunity.api.education.security.EducationRole catalogueRole=com.manacommunity.api.education.security.EducationRole.parse(role).filter(r->r!=com.manacommunity.api.education.security.EducationRole.OWNER).orElseThrow(()->bad("Unsupported institution member role"));
        String storedRole=catalogueRole.legacyAlias();
        jdbc.update("INSERT INTO manacommunity.education_institution_members(institution_id,community_id,user_id,role,status,created_by) VALUES (?,?,?,?,'ACTIVE',?) ON CONFLICT (institution_id,user_id) DO UPDATE SET role=EXCLUDED.role,status='ACTIVE',updated_at=NOW()",institutionId,cid,uid,storedRole,user(actor));
        if(permissionService!=null)permissionService.assignRoles(actor,institutionId,uid,java.util.List.of(catalogueRole.name()));
        return one("SELECT * FROM manacommunity.education_institution_members WHERE institution_id=? AND community_id=? AND user_id=?",institutionId,cid,uid);
    }

    @Transactional
    public Map<String,Object> submitVerification(UserPrincipal actor,long institutionId,Map<String,Object> body) {
        long cid=community(actor); requireAdmin(actor,institutionId);
        List<UUID> ids=uuidList(body.get("mediaIds")); if(ids.isEmpty())throw bad("At least one uploaded evidence media ID is required");
        List<com.manacommunity.api.media.entity.MediaObject> files=media.findByExternalIdInAndDeletedFalse(ids);
        if(files.size()!=new HashSet<>(ids).size() || files.stream().anyMatch(m->m.getCommunityId()==null||!m.getCommunityId().equals(cid)||m.getModule()!=MediaModule.EDUCATION||!Long.toString(institutionId).equals(m.getModuleId())||!Objects.equals(m.getUploadedBy(),user(actor)))) throw bad("Evidence must be uploaded by you for this institution in the EDUCATION module");
        Long vid=insertId("INSERT INTO manacommunity.education_verifications(institution_id,community_id,submitted_by) VALUES (?,?,?) RETURNING id",institutionId,cid,user(actor));
        for(UUID mediaId:ids)jdbc.update("INSERT INTO manacommunity.education_verification_evidence(verification_id,community_id,media_id) VALUES (?,?,?)",vid,cid,mediaId);
        jdbc.update("UPDATE manacommunity.education_institutions SET status='PENDING_VERIFICATION',rejection_reason=NULL,updated_at=NOW() WHERE id=? AND community_id=?",institutionId,cid);
        return one("SELECT * FROM manacommunity.education_verifications WHERE id=? AND community_id=?",vid,cid);
    }

    @Transactional
    public Map<String,Object> reviewVerification(UserPrincipal actor,long institutionId,long verificationId,Map<String,Object> body) {
        long cid=community(actor); if(!hasAuthority(actor,"ROLE_SUPER_ADMIN","SUPER_ADMIN"))throw forbidden("Only a super administrator can review institution verification");
        String decision=required(body,"decision").toUpperCase(Locale.ROOT); if(!Set.of("APPROVED","REJECTED").contains(decision))throw bad("decision must be APPROVED or REJECTED");
        Map<String,Object> verification=one("SELECT * FROM manacommunity.education_verifications WHERE id=? AND institution_id=? AND community_id=? FOR UPDATE",verificationId,institutionId,cid);
        if(!"PENDING".equals(String.valueOf(verification.get("status"))))throw bad("Only pending verification can be reviewed");
        String note=Objects.toString(body.get("reviewNote"),null);
        jdbc.update("UPDATE manacommunity.education_verifications SET status=?,reviewed_by=?,reviewed_at=NOW(),review_note=? WHERE id=? AND community_id=?",decision,user(actor),note,verificationId,cid);
        String institutionStatus=decision.equals("APPROVED")?"VERIFIED":"REJECTED";
        jdbc.update("UPDATE manacommunity.education_institutions SET status=?,verified_by=?,verified_at=CASE WHEN ?='VERIFIED' THEN NOW() ELSE NULL END,rejection_reason=?,updated_at=NOW() WHERE id=? AND community_id=?",institutionStatus,user(actor),institutionStatus,decision.equals("REJECTED")?note:null,institutionId,cid);
        return one("SELECT * FROM manacommunity.education_verifications WHERE id=? AND community_id=?",verificationId,cid);
    }

    @Transactional(readOnly = true)
    public List<Map<String,Object>> verificationEvidence(UserPrincipal actor,long institutionId,long verificationId) {
        long cid=community(actor);requireAdmin(actor,institutionId);
        one("SELECT id FROM manacommunity.education_verifications WHERE id=? AND institution_id=? AND community_id=?",verificationId,institutionId,cid);
        return jdbc.queryForList("SELECT media_id,created_at FROM manacommunity.education_verification_evidence WHERE verification_id=? AND community_id=? ORDER BY id",verificationId,cid);
    }

    @Transactional
    public Map<String,Object> create(UserPrincipal actor,long institutionId,String kind,Map<String,Object> b) {
        long cid=community(actor); requireAdmin(actor,institutionId); long uid=user(actor); Long id;
        switch(kind){
            case "academic-years" -> { LocalDate start=date(b,"startsOn"), end=date(b,"endsOn"); if(!end.isAfter(start))throw bad("endsOn must be after startsOn"); Integer overlap=jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_academic_years WHERE institution_id=? AND community_id=? AND starts_on<=? AND ends_on>=?",Integer.class,institutionId,cid,Date.valueOf(end),Date.valueOf(start)); if(overlap!=null&&overlap>0)throw bad("Academic years cannot overlap"); id=insertId("INSERT INTO manacommunity.education_academic_years(institution_id,community_id,name,starts_on,ends_on,created_by) VALUES (?,?,?,?,?,?) RETURNING id",institutionId,cid,required(b,"name"),Date.valueOf(start),Date.valueOf(end),uid); }
            case "departments" -> id=insertId("INSERT INTO manacommunity.education_departments(institution_id,community_id,code,name,description,created_by) VALUES (?,?,?,?,?,?) RETURNING id",institutionId,cid,required(b,"code"),required(b,"name"),b.get("description"),uid);
            case "courses" -> id=insertId("INSERT INTO manacommunity.education_courses(institution_id,community_id,department_id,code,name,description,grade_level,created_by) VALUES (?,?,?,?,?,?,?,?) RETURNING id",institutionId,cid,nullableNumber(b,"departmentId"),required(b,"code"),required(b,"name"),b.get("description"),b.get("gradeLevel"),uid);
            case "classes" -> id=insertId("INSERT INTO manacommunity.education_classes(institution_id,community_id,branch_id,grade_level,name,code,created_by) VALUES (?,?,?,?,?,?,?) RETURNING id",institutionId,cid,number(b,"branchId"),required(b,"gradeLevel"),required(b,"name"),required(b,"code"),uid);
            case "sections" -> {long branch=number(b,"branchId"), cls=number(b,"classId"), year=number(b,"academicYearId");one("SELECT id FROM manacommunity.education_classes WHERE id=? AND institution_id=? AND community_id=? AND branch_id=? AND active=true",cls,institutionId,cid,branch);one("SELECT id FROM manacommunity.education_academic_years WHERE id=? AND institution_id=? AND community_id=?",year,institutionId,cid);id=insertId("INSERT INTO manacommunity.education_sections(institution_id,community_id,branch_id,class_id,academic_year_id,name,capacity,created_by) VALUES (?,?,?,?,?,?,?,?) RETURNING id",institutionId,cid,branch,cls,year,required(b,"name"),optionalInt(b,"capacity",0),uid);}
            case "students" -> { id=insertId("INSERT INTO manacommunity.education_students(institution_id,community_id,branch_id,admission_number,given_name,family_name,date_of_birth,gender,admission_date,preferred_name,email,phone,address,nationality,blood_group,emergency_contact_name,emergency_contact_phone,created_by) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?) RETURNING id",institutionId,cid,number(b,"branchId"),required(b,"admissionNumber"),required(b,"givenName"),b.get("familyName"),nullableDate(b,"dateOfBirth"),b.get("gender"),nullableDate(b,"admissionDate")==null?Date.valueOf(LocalDate.now()):nullableDate(b,"admissionDate"),b.get("preferredName"),b.get("email"),b.get("phone"),b.get("address"),b.get("nationality"),b.get("bloodGroup"),b.get("emergencyContactName"),b.get("emergencyContactPhone"),uid);jdbc.update("UPDATE manacommunity.education_students SET student_code=? WHERE id=? AND institution_id=? AND community_id=?","STU-"+institutionId+"-"+id,id,institutionId,cid); addGuardians(actor,institutionId,id,b.get("guardianUserIds")); }
            case "curricula" -> {long branch=number(b,"branchId"),cls=number(b,"classId"),course=number(b,"courseId"),year=number(b,"academicYearId");one("SELECT id FROM manacommunity.education_classes WHERE id=? AND institution_id=? AND community_id=? AND branch_id=?",cls,institutionId,cid,branch);one("SELECT id FROM manacommunity.education_courses WHERE id=? AND institution_id=? AND community_id=? AND active=true",course,institutionId,cid);one("SELECT id FROM manacommunity.education_academic_years WHERE id=? AND institution_id=? AND community_id=?",year,institutionId,cid);id=insertId("INSERT INTO manacommunity.education_curricula(institution_id,community_id,branch_id,class_id,course_id,academic_year_id,title,description,created_by) VALUES (?,?,?,?,?,?,?,?,?) RETURNING id",institutionId,cid,branch,cls,course,year,required(b,"title"),b.get("description"),uid);}
            case "calendar" -> {long branch=number(b,"branchId");Long year=nullableNumber(b,"academicYearId"),section=nullableNumber(b,"sectionId");String eventType=value(b,"eventType","OTHER").toUpperCase(Locale.ROOT),eventStatus=value(b,"status","DRAFT").toUpperCase(Locale.ROOT);if(!Set.of("TERM","EXAM","HOLIDAY","EVENT","DEADLINE","OTHER").contains(eventType)||!Set.of("DRAFT","PUBLISHED").contains(eventStatus))throw bad("Invalid calendar event type or status");if(section!=null){Map<String,Object>s=one("SELECT branch_id,academic_year_id FROM manacommunity.education_sections WHERE id=? AND institution_id=? AND community_id=?",section,institutionId,cid);if(!Objects.equals(((Number)s.get("branch_id")).longValue(),branch)||(year!=null&&!Objects.equals(((Number)s.get("academic_year_id")).longValue(),year)))throw bad("Calendar section must match the selected branch and academic year");}id=insertId("INSERT INTO manacommunity.education_calendar_events(institution_id,community_id,branch_id,academic_year_id,section_id,title,description,event_type,starts_at,ends_at,all_day,status,created_by) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?) RETURNING id",institutionId,cid,branch,year,section,required(b,"title"),b.get("description"),eventType,timestamp(b,"startsAt"),timestamp(b,"endsAt"),Boolean.TRUE.equals(b.get("allDay")),eventStatus,uid);}
            case "teacher-allocations" -> { long teacher=number(b,"teacherUserId"),branch=number(b,"branchId"),year=number(b,"academicYearId"),section=number(b,"sectionId"),course=number(b,"courseId"); if(jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_institution_members WHERE institution_id=? AND community_id=? AND user_id=? AND role='TEACHER' AND status='ACTIVE'",Long.class,institutionId,cid,teacher)==0)throw bad("Teacher must have an active TEACHER membership");one("SELECT id FROM manacommunity.education_sections WHERE id=? AND institution_id=? AND community_id=? AND branch_id=? AND academic_year_id=? AND active=true",section,institutionId,cid,branch,year);one("SELECT id FROM manacommunity.education_courses WHERE id=? AND institution_id=? AND community_id=? AND active=true",course,institutionId,cid);id=insertId("INSERT INTO manacommunity.education_teacher_allocations(institution_id,community_id,branch_id,academic_year_id,section_id,course_id,teacher_user_id,allocated_by) VALUES (?,?,?,?,?,?,?,?) RETURNING id",institutionId,cid,branch,year,section,course,teacher,uid);}
            default -> throw notFound("Unknown education resource");
        }
        String table=switch(kind){case "academic-years"->"education_academic_years";case "departments"->"education_departments";case "courses"->"education_courses";case "classes"->"education_classes";case "sections"->"education_sections";case "students"->"education_students";case "curricula"->"education_curricula";case "calendar"->"education_calendar_events";default->"education_teacher_allocations";};
        if("calendar".equals(kind)&&readCache!=null)readCache.evictCalendar(institutionId,cid);
        return one("SELECT * FROM manacommunity."+table+" WHERE id=? AND community_id=?",id,cid);
    }

    @Transactional
    public Map<String,Object> activateYear(UserPrincipal actor,long institutionId,long yearId) {
        long cid=community(actor); requireAdmin(actor,institutionId);
        one("SELECT id FROM manacommunity.education_academic_years WHERE id=? AND institution_id=? AND community_id=? FOR UPDATE",yearId,institutionId,cid);
        jdbc.update("UPDATE manacommunity.education_academic_years SET status='COMPLETED',updated_at=NOW() WHERE institution_id=? AND community_id=? AND status='ACTIVE' AND id<>?",institutionId,cid,yearId);
        jdbc.update("UPDATE manacommunity.education_academic_years SET status='ACTIVE',updated_at=NOW() WHERE id=? AND institution_id=? AND community_id=?",yearId,institutionId,cid);
        return one("SELECT * FROM manacommunity.education_academic_years WHERE id=? AND community_id=?",yearId,cid);
    }

    @Transactional
    public Map<String,Object> changeStatus(UserPrincipal actor,long institutionId,String kind,long recordId,Map<String,Object>b) {
        long cid=community(actor);requireAdmin(actor,institutionId);String status=required(b,"status").toUpperCase(Locale.ROOT);
        String table;Set<String> allowed;
        switch(kind){case "branches"->{table="education_branches";allowed=Set.of("ACTIVE","INACTIVE");}case "academic-years"->{table="education_academic_years";allowed=Set.of("PLANNED","ACTIVE","COMPLETED");}case "students"->{table="education_students";allowed=Set.of("REJECTED","WITHDRAWN","GRADUATED");}case "curricula"->{table="education_curricula";allowed=Set.of("DRAFT","PUBLISHED","ARCHIVED");}case "calendar"->{table="education_calendar_events";allowed=Set.of("DRAFT","PUBLISHED","CANCELLED");}default->throw bad("Status changes are not supported for this resource");}
        if(!allowed.contains(status))throw bad("Invalid status for "+kind);
        if(kind.equals("students")){Map<String,Object> student=one("SELECT status FROM manacommunity.education_students WHERE id=? AND institution_id=? AND community_id=? FOR UPDATE",recordId,institutionId,cid);if(!"APPLIED".equals(String.valueOf(student.get("status"))))throw bad("Only an applied student can be rejected or withdrawn");jdbc.update("UPDATE manacommunity.education_students SET status=?,updated_at=NOW() WHERE id=? AND institution_id=? AND community_id=?",status,recordId,institutionId,cid);}
        else jdbc.update("UPDATE manacommunity."+table+" SET status=?,updated_at=NOW() WHERE id=? AND institution_id=? AND community_id=?",status,recordId,institutionId,cid);
        if("calendar".equals(kind)&&readCache!=null)readCache.evictCalendar(institutionId,cid);
        return one("SELECT * FROM manacommunity."+table+" WHERE id=? AND institution_id=? AND community_id=?",recordId,institutionId,cid);
    }

    @Transactional
    public Map<String,Object> admit(UserPrincipal actor,long institutionId,long studentId,Map<String,Object>b) {
        long cid=community(actor); requireAdmin(actor,institutionId); long uid=user(actor);
        Map<String,Object> student=one("SELECT * FROM manacommunity.education_students WHERE id=? AND institution_id=? AND community_id=? FOR UPDATE",studentId,institutionId,cid);
        if(!"APPLIED".equals(String.valueOf(student.get("status"))))throw bad("Only an applied student can be admitted");
        long section=number(b,"sectionId"), year=number(b,"academicYearId"), branch=number(b,"branchId");
        one("SELECT id FROM manacommunity.education_sections WHERE id=? AND institution_id=? AND community_id=? AND branch_id=? AND academic_year_id=? AND active=true",section,institutionId,cid,branch,year);
        jdbc.update("UPDATE manacommunity.education_students SET status='ADMITTED',branch_id=?,updated_at=NOW() WHERE id=? AND community_id=?",branch,studentId,cid);
        Long enrollment=insertId("INSERT INTO manacommunity.education_student_enrollments(institution_id,community_id,student_id,branch_id,section_id,academic_year_id,created_by) VALUES (?,?,?,?,?,?,?) RETURNING id",institutionId,cid,studentId,branch,section,year,uid);
        return one("SELECT * FROM manacommunity.education_student_enrollments WHERE id=? AND community_id=?",enrollment,cid);
    }

    @Transactional
    public Map<String,Object> transfer(UserPrincipal actor,long institutionId,long studentId,Map<String,Object>b) {
        long cid=community(actor); requireAdmin(actor,institutionId); long uid=user(actor); Date date=nullableDate(b,"transferDate"); if(date==null)date=Date.valueOf(LocalDate.now());
        Map<String,Object> student=one("SELECT * FROM manacommunity.education_students WHERE id=? AND institution_id=? AND community_id=? FOR UPDATE",studentId,institutionId,cid);
        if(!"ADMITTED".equals(String.valueOf(student.get("status"))))throw bad("Only an admitted student can be transferred");
        Map<String,Object> old=one("SELECT * FROM manacommunity.education_student_enrollments WHERE student_id=? AND institution_id=? AND community_id=? AND status='ACTIVE' FOR UPDATE",studentId,institutionId,cid);
        long branch=number(b,"branchId"),section=number(b,"sectionId"),year=number(b,"academicYearId");
        one("SELECT id FROM manacommunity.education_sections WHERE id=? AND institution_id=? AND community_id=? AND branch_id=? AND academic_year_id=? AND active=true",section,institutionId,cid,branch,year);
        jdbc.update("UPDATE manacommunity.education_student_enrollments SET status='TRANSFERRED',ended_on=?,transfer_reason=? WHERE id=? AND community_id=?",date,b.get("reason"),old.get("id"),cid);
        Long newId=insertId("INSERT INTO manacommunity.education_student_enrollments(institution_id,community_id,student_id,branch_id,section_id,academic_year_id,status,enrolled_on,created_by) VALUES (?,?,?,?,?,?,'ACTIVE',?,?) RETURNING id",institutionId,cid,studentId,branch,section,year,date,uid);
        jdbc.update("INSERT INTO manacommunity.education_student_transfers(institution_id,community_id,student_id,from_enrollment_id,to_enrollment_id,reason,transferred_on,transferred_by) VALUES (?,?,?,?,?,?,?,?)",institutionId,cid,studentId,old.get("id"),newId,b.get("reason"),date,uid);
        jdbc.update("UPDATE manacommunity.education_students SET branch_id=?,status='ADMITTED',updated_at=NOW() WHERE id=? AND community_id=?",branch,studentId,cid);
        return one("SELECT * FROM manacommunity.education_student_enrollments WHERE id=? AND community_id=?",newId,cid);
    }

    @Transactional
    public Map<String,Object> addSyllabusUnit(UserPrincipal actor,long institutionId,long curriculumId,Map<String,Object>b) {
        long cid=community(actor); requireAdmin(actor,institutionId); one("SELECT id FROM manacommunity.education_curricula WHERE id=? AND institution_id=? AND community_id=?",curriculumId,institutionId,cid);
        Long id=insertId("INSERT INTO manacommunity.education_syllabus_units(curriculum_id,community_id,sequence_number,title,topics,learning_outcomes,starts_on,ends_on,created_by) VALUES (?,?,?,?,?,?,?,?,?) RETURNING id",curriculumId,cid,number(b,"sequenceNumber"),required(b,"title"),b.get("topics"),b.get("learningOutcomes"),nullableDate(b,"startsOn"),nullableDate(b,"endsOn"),user(actor));
        return one("SELECT * FROM manacommunity.education_syllabus_units WHERE id=? AND community_id=?",id,cid);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> syllabus(UserPrincipal actor,long institutionId,long curriculumId) { long cid=community(actor);requireMember(actor,institutionId,false);one("SELECT id FROM manacommunity.education_curricula WHERE id=? AND institution_id=? AND community_id=?",curriculumId,institutionId,cid);return jdbc.queryForList("SELECT * FROM manacommunity.education_syllabus_units WHERE curriculum_id=? AND community_id=? ORDER BY sequence_number",curriculumId,cid); }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> subscriptionPlans(UserPrincipal actor) {
        user(actor);
        return jdbc.queryForList("SELECT code,name,monthly_price,annual_price,max_students,max_branches,modules::text AS modules,active FROM manacommunity.education_subscription_plans WHERE active=TRUE ORDER BY monthly_price");
    }

    @Transactional(readOnly=true)
    public Map<String,Object> subscription(UserPrincipal actor,long institutionId) {
        long cid=community(actor);requireMember(actor,institutionId,false);
        Integer admittedStudents=jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_students WHERE institution_id=? AND community_id=? AND status='ADMITTED'",Integer.class,institutionId,cid);
        Integer branchCount=jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_branches WHERE institution_id=? AND community_id=? AND status='ACTIVE'",Integer.class,institutionId,cid);
        List<Map<String,Object>> existing=jdbc.queryForList("SELECT s.*,p.name AS plan_name,p.modules::text AS modules FROM manacommunity.education_institution_subscriptions s JOIN manacommunity.education_subscription_plans p ON p.code=s.plan_code WHERE s.institution_id=? AND s.community_id=?",institutionId,cid);
        Map<String,Object> sub=existing.isEmpty()?Map.of("institutionId",institutionId,"planCode","FREE_PILOT","planName","Pilot Starter","billingCycle","MONTHLY","status","ACTIVE","price",0,"maxStudents",150,"maxBranches",1):new LinkedHashMap<>(existing.get(0));
        Map<String,Object> out=new LinkedHashMap<>(sub);
        out.put("activeStudents",admittedStudents==null?0:admittedStudents);
        out.put("activeBranches",branchCount==null?0:branchCount);
        return out;
    }

    @Transactional
    public Map<String,Object> updateSubscription(UserPrincipal actor,long institutionId,Map<String,Object> b) {
        long cid=community(actor);requireAdmin(actor,institutionId);long uid=user(actor);
        String planCode=required(b,"planCode").toUpperCase(Locale.ROOT);
        String cycle=value(b,"billingCycle","MONTHLY").toUpperCase(Locale.ROOT);
        if(!Set.of("MONTHLY","ANNUAL").contains(cycle))throw bad("billingCycle must be MONTHLY or ANNUAL");
        Map<String,Object> plan=one("SELECT * FROM manacommunity.education_subscription_plans WHERE code=? AND active=TRUE",planCode);
        int maxStudents=((Number)plan.get("max_students")).intValue(), maxBranches=((Number)plan.get("max_branches")).intValue();
        int currentStudents=Optional.ofNullable(jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_students WHERE institution_id=? AND community_id=? AND status='ADMITTED'",Integer.class,institutionId,cid)).orElse(0);
        int currentBranches=Optional.ofNullable(jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_branches WHERE institution_id=? AND community_id=? AND status='ACTIVE'",Integer.class,institutionId,cid)).orElse(0);
        if(currentStudents>maxStudents||currentBranches>maxBranches)throw bad("Current students/branches exceed target plan quota");
        java.math.BigDecimal price=(java.math.BigDecimal)("ANNUAL".equals(cycle)?plan.get("annual_price"):plan.get("monthly_price"));
        LocalDate starts=LocalDate.now(), renews="ANNUAL".equals(cycle)?starts.plusYears(1):starts.plusMonths(1);
        Long subId=insertId("""
                INSERT INTO manacommunity.education_institution_subscriptions(institution_id,community_id,plan_code,billing_cycle,status,price,max_students,max_branches,starts_on,renews_on,created_by)
                VALUES (?,?,?,?,'ACTIVE',?,?,?,?,?,?)
                ON CONFLICT (institution_id) DO UPDATE SET plan_code=EXCLUDED.plan_code,billing_cycle=EXCLUDED.billing_cycle,status='ACTIVE',price=EXCLUDED.price,max_students=EXCLUDED.max_students,max_branches=EXCLUDED.max_branches,starts_on=EXCLUDED.starts_on,renews_on=EXCLUDED.renews_on,updated_at=NOW()
                RETURNING id
                """,institutionId,cid,planCode,cycle,price,maxStudents,maxBranches,Date.valueOf(starts),Date.valueOf(renews),uid);
        String invoiceStatus=price.signum()==0?"WAIVED":"ISSUED";
        jdbc.update("INSERT INTO manacommunity.education_subscription_invoices(subscription_id,institution_id,community_id,amount,billing_period,status,paid_at) VALUES (?,?,?,?,?,?,CASE WHEN ?='WAIVED' THEN NOW() ELSE NULL END)",
                subId,institutionId,cid,price,starts+" to "+renews,invoiceStatus,invoiceStatus);
        return subscription(actor,institutionId);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> subscriptionInvoices(UserPrincipal actor,long institutionId) {
        long cid=community(actor);requireAdmin(actor,institutionId);
        return jdbc.queryForList("SELECT * FROM manacommunity.education_subscription_invoices WHERE institution_id=? AND community_id=? ORDER BY issued_at DESC",institutionId,cid);
    }

    @Transactional
    public Map<String,Object> checkSubscriptionRenewals(UserPrincipal actor,long institutionId) {
        long cid=community(actor);requireAdmin(actor,institutionId);
        int pastDue=jdbc.update("UPDATE manacommunity.education_institution_subscriptions SET status='PAST_DUE',updated_at=NOW() WHERE institution_id=? AND community_id=? AND status='ACTIVE' AND renews_on<CURRENT_DATE",institutionId,cid);
        List<Map<String,Object>> dueSoon=jdbc.queryForList("SELECT id,plan_code,status,renews_on FROM manacommunity.education_institution_subscriptions WHERE institution_id=? AND community_id=? AND renews_on<=CURRENT_DATE+14",institutionId,cid);
        return Map.of("markedPastDue",pastDue,"upcomingOrDue",dueSoon);
    }

    @Transactional
    public Map<String,Object> createEnquiry(UserPrincipal actor,long institutionId,Map<String,Object>b) {
        long cid=community(actor);requireAdmin(actor,institutionId);
        long branch=number(b,"branchId");
        one("SELECT id FROM manacommunity.education_branches WHERE id=? AND institution_id=? AND community_id=?",branch,institutionId,cid);
        String code="ENQ-"+institutionId+"-"+UUID.randomUUID().toString().substring(0,6).toUpperCase(Locale.ROOT);
        Long id=insertId("INSERT INTO manacommunity.education_admission_enquiries(institution_id,community_id,branch_id,academic_year_id,enquiry_code,applicant_name,guardian_name,phone,email,target_class_name,source,follow_up_on,notes,created_by) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?) RETURNING id",
                institutionId,cid,branch,nullableNumber(b,"academicYearId"),code,required(b,"applicantName"),b.get("guardianName"),b.get("phone"),b.get("email"),b.get("targetClassName"),value(b,"source","DIRECT").toUpperCase(Locale.ROOT),nullableDate(b,"followUpOn"),b.get("notes"),user(actor));
        return one("SELECT * FROM manacommunity.education_admission_enquiries WHERE id=? AND community_id=?",id,cid);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> enquiries(UserPrincipal actor,long institutionId) {
        long cid=community(actor);requireMember(actor,institutionId,false);
        return jdbc.queryForList("SELECT * FROM manacommunity.education_admission_enquiries WHERE institution_id=? AND community_id=? ORDER BY created_at DESC",institutionId,cid);
    }

    @Transactional
    public Map<String,Object> updateEnquiryStatus(UserPrincipal actor,long institutionId,long enquiryId,Map<String,Object>b) {
        long cid=community(actor);requireAdmin(actor,institutionId);
        String status=required(b,"status").toUpperCase(Locale.ROOT);
        if(!Set.of("NEW","CONTACTED","APPLIED","SHORTLISTED","ADMITTED","CLOSED").contains(status))throw bad("Invalid enquiry status");
        int n=jdbc.update("UPDATE manacommunity.education_admission_enquiries SET status=?,notes=COALESCE(?,notes),updated_at=NOW() WHERE id=? AND institution_id=? AND community_id=?",status,b.get("notes"),enquiryId,institutionId,cid);
        if(n==0)throw notFound("Enquiry not found");
        return one("SELECT * FROM manacommunity.education_admission_enquiries WHERE id=? AND community_id=?",enquiryId,cid);
    }

    @Transactional
    public Map<String,Object> createMeritList(UserPrincipal actor,long institutionId,Map<String,Object>b) {
        long cid=community(actor);requireAdmin(actor,institutionId);
        long id=insertId("INSERT INTO manacommunity.education_merit_lists(institution_id,community_id,branch_id,academic_year_id,class_id,title,cutoff_score,published,created_by) VALUES (?,?,?,?,?,?,?,?,?) RETURNING id",
                institutionId,cid,number(b,"branchId"),number(b,"academicYearId"),nullableNumber(b,"classId"),required(b,"title"),b.get("cutoffScore")==null?java.math.BigDecimal.ZERO:new java.math.BigDecimal(b.get("cutoffScore").toString()),Boolean.TRUE.equals(b.get("published")),user(actor));
        return one("SELECT * FROM manacommunity.education_merit_lists WHERE id=? AND community_id=?",id,cid);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> meritLists(UserPrincipal actor,long institutionId) {
        long cid=community(actor);requireMember(actor,institutionId,false);
        return jdbc.queryForList("SELECT * FROM manacommunity.education_merit_lists WHERE institution_id=? AND community_id=? ORDER BY created_at DESC",institutionId,cid);
    }

    @Transactional
    public Map<String,Object> addMeritEntry(UserPrincipal actor,long institutionId,long listId,Map<String,Object>b) {
        long cid=community(actor);requireAdmin(actor,institutionId);
        one("SELECT id FROM manacommunity.education_merit_lists WHERE id=? AND institution_id=? AND community_id=?",listId,institutionId,cid);
        long id=insertId("INSERT INTO manacommunity.education_merit_list_entries(merit_list_id,institution_id,community_id,enquiry_id,applicant_name,rank_number,score,status) VALUES (?,?,?,?,?,?,?,?) RETURNING id",
                listId,institutionId,cid,nullableNumber(b,"enquiryId"),required(b,"applicantName"),number(b,"rankNumber"),new java.math.BigDecimal(required(b,"score")),value(b,"status","SELECTED").toUpperCase(Locale.ROOT));
        return one("SELECT * FROM manacommunity.education_merit_list_entries WHERE id=? AND community_id=?",id,cid);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> meritEntries(UserPrincipal actor,long institutionId,long listId) {
        long cid=community(actor);requireMember(actor,institutionId,false);
        return jdbc.queryForList("SELECT * FROM manacommunity.education_merit_list_entries WHERE merit_list_id=? AND institution_id=? AND community_id=? ORDER BY rank_number",listId,institutionId,cid);
    }

    @Transactional
    public Map<String,Object> createLeave(UserPrincipal actor,long institutionId,Map<String,Object>b) {
        long cid=community(actor),uid=user(actor);
        String type=value(b,"applicantType","STAFF").toUpperCase(Locale.ROOT);
        if(!Set.of("STUDENT","STAFF").contains(type))throw bad("applicantType must be STUDENT or STAFF");
        Long studentId=nullableNumber(b,"studentId");
        LocalDate starts=date(b,"startsOn"),ends=date(b,"endsOn");
        if(ends.isBefore(starts))throw bad("endsOn must not precede startsOn");
        long id=insertId("INSERT INTO manacommunity.education_leave_requests(institution_id,community_id,applicant_type,student_id,user_id,starts_on,ends_on,reason) VALUES (?,?,?,?,?,?,?,?) RETURNING id",
                institutionId,cid,type,studentId,uid,Date.valueOf(starts),Date.valueOf(ends),required(b,"reason"));
        return one("SELECT * FROM manacommunity.education_leave_requests WHERE id=? AND community_id=?",id,cid);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> leaves(UserPrincipal actor,long institutionId) {
        long cid=community(actor);
        try {
            requireMember(actor,institutionId,false);
            return jdbc.queryForList("SELECT * FROM manacommunity.education_leave_requests WHERE institution_id=? AND community_id=? ORDER BY created_at DESC",institutionId,cid);
        } catch (ResponseStatusException ex) {
            return jdbc.queryForList("SELECT * FROM manacommunity.education_leave_requests WHERE institution_id=? AND community_id=? AND user_id=? ORDER BY created_at DESC",institutionId,cid,user(actor));
        }
    }

    @Transactional
    public Map<String,Object> reviewLeave(UserPrincipal actor,long institutionId,long leaveId,Map<String,Object>b) {
        long cid=community(actor);requireAdmin(actor,institutionId);
        String status=required(b,"status").toUpperCase(Locale.ROOT);
        if(!Set.of("APPROVED","REJECTED").contains(status))throw bad("status must be APPROVED or REJECTED");
        int n=jdbc.update("UPDATE manacommunity.education_leave_requests SET status=?,reviewed_by=?,reviewed_at=NOW(),review_note=? WHERE id=? AND institution_id=? AND community_id=? AND status='PENDING'",
                status,user(actor),b.get("reviewNote"),leaveId,institutionId,cid);
        if(n==0)throw notFound("Pending leave request not found");
        return one("SELECT * FROM manacommunity.education_leave_requests WHERE id=? AND community_id=?",leaveId,cid);
    }

    @Transactional
    public Map<String,Object> recordStaffAttendance(UserPrincipal actor,long institutionId,Map<String,Object>b) {
        long cid=community(actor);requireAdmin(actor,institutionId);
        long staffId=number(b,"userId");
        String status=required(b,"status").toUpperCase(Locale.ROOT);
        if(!Set.of("PRESENT","ABSENT","LATE","HALF_DAY","ON_LEAVE").contains(status))throw bad("Invalid staff attendance status");
        Date when=nullableDate(b,"attendanceDate")==null?Date.valueOf(LocalDate.now()):nullableDate(b,"attendanceDate");
        Long id=insertId("INSERT INTO manacommunity.education_staff_attendance(institution_id,community_id,branch_id,user_id,attendance_date,status,note,recorded_by) VALUES (?,?,?,?,?,?,?,?) ON CONFLICT (institution_id,user_id,attendance_date) DO UPDATE SET status=EXCLUDED.status,note=EXCLUDED.note,recorded_by=EXCLUDED.recorded_by,recorded_at=NOW() RETURNING id",
                institutionId,cid,nullableNumber(b,"branchId"),staffId,when,status,b.get("note"),user(actor));
        return one("SELECT * FROM manacommunity.education_staff_attendance WHERE id=? AND community_id=?",id,cid);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> staffAttendance(UserPrincipal actor,long institutionId) {
        long cid=community(actor);requireMember(actor,institutionId,false);
        return jdbc.queryForList("SELECT a.*,u.email AS staff_email FROM manacommunity.education_staff_attendance a JOIN manacommunity.app_user u ON u.id=a.user_id WHERE a.institution_id=? AND a.community_id=? ORDER BY a.attendance_date DESC,a.id DESC LIMIT 200",institutionId,cid);
    }

    @Transactional
    public Map<String,Object> createTicket(UserPrincipal actor,long institutionId,Map<String,Object>b) {
        long cid=community(actor),uid=user(actor);
        String priority=value(b,"priority","MEDIUM").toUpperCase(Locale.ROOT);
        if(!Set.of("LOW","MEDIUM","HIGH").contains(priority))throw bad("Invalid ticket priority");
        Long id=insertId("INSERT INTO manacommunity.education_support_tickets(institution_id,community_id,requester_user_id,category,subject,description,priority,due_at) VALUES (?,?,?,?,?,?,?, NOW() + (? || ' hours')::interval) RETURNING id",
                institutionId,cid,uid,value(b,"category","GENERAL").toUpperCase(Locale.ROOT),required(b,"subject"),required(b,"description"),priority,String.valueOf(EducationComplaintService.slaHours(priority)));
        return one("SELECT * FROM manacommunity.education_support_tickets WHERE id=? AND community_id=?",id,cid);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> tickets(UserPrincipal actor,long institutionId) {
        long cid=community(actor);
        try {
            requireMember(actor,institutionId,false);
            return jdbc.queryForList("SELECT * FROM manacommunity.education_support_tickets WHERE institution_id=? AND community_id=? ORDER BY created_at DESC",institutionId,cid);
        } catch (ResponseStatusException ex) {
            return jdbc.queryForList("SELECT * FROM manacommunity.education_support_tickets WHERE institution_id=? AND community_id=? AND requester_user_id=? ORDER BY created_at DESC",institutionId,cid,user(actor));
        }
    }

    @Transactional
    public Map<String,Object> updateTicketStatus(UserPrincipal actor,long institutionId,long ticketId,Map<String,Object>b) {
        long cid=community(actor);requireAdmin(actor,institutionId);
        String status=required(b,"status").toUpperCase(Locale.ROOT);
        if(!Set.of("OPEN","IN_PROGRESS","RESOLVED","CLOSED").contains(status))throw bad("Invalid ticket status");
        int n=jdbc.update("UPDATE manacommunity.education_support_tickets SET status=?,resolution_note=COALESCE(?,resolution_note),updated_at=NOW() WHERE id=? AND institution_id=? AND community_id=?",
                status,b.get("resolutionNote"),ticketId,institutionId,cid);
        if(n==0)throw notFound("Support ticket not found");
        return one("SELECT * FROM manacommunity.education_support_tickets WHERE id=? AND community_id=?",ticketId,cid);
    }

    @Transactional
    public Map<String,Object> bulkImportStudents(UserPrincipal actor,long institutionId,List<Map<String,Object>> rows) {
        long cid=community(actor);requireAdmin(actor,institutionId);
        if(rows==null||rows.isEmpty()||rows.size()>500)throw bad("rows must contain 1 to 500 students");
        List<Long> ids=new ArrayList<>();
        for(Map<String,Object> row:rows) {
            long branch=number(row,"branchId");
            Long id=insertId("INSERT INTO manacommunity.education_students(institution_id,community_id,branch_id,admission_number,given_name,family_name,email,phone,admission_date,created_by) VALUES (?,?,?,?,?,?,?,?,COALESCE(?,CURRENT_DATE),?) RETURNING id",
                    institutionId,cid,branch,required(row,"admissionNumber"),required(row,"givenName"),row.get("familyName"),row.get("email"),row.get("phone"),nullableDate(row,"admissionDate"),user(actor));
            jdbc.update("UPDATE manacommunity.education_students SET student_code=? WHERE id=? AND institution_id=? AND community_id=?","STU-"+institutionId+"-"+id,id,institutionId,cid);
            ids.add(id);
        }
        return Map.of("imported",ids.size(),"studentIds",ids);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> substitutionCandidates(UserPrincipal actor,long institutionId,int dayOfWeek,String startsAt,String endsAt,LocalDate substitutionDate,Long excludeTeacherUserId) {
        long cid=community(actor);requireAdmin(actor,institutionId);
        if(dayOfWeek<1||dayOfWeek>7)throw bad("dayOfWeek must be 1..7");
        java.sql.Time start=java.sql.Time.valueOf(java.time.LocalTime.parse(startsAt));
        java.sql.Time end=java.sql.Time.valueOf(java.time.LocalTime.parse(endsAt));
        Date targetDate=Date.valueOf(substitutionDate);
        return jdbc.queryForList("""
                SELECT m.user_id,u.full_name,u.email
                FROM manacommunity.education_institution_members m
                JOIN manacommunity.app_user u ON u.id=m.user_id
                WHERE m.institution_id=? AND m.community_id=? AND m.role='TEACHER' AND m.status='ACTIVE'
                  AND (?::bigint IS NULL OR m.user_id<>?)
                  AND NOT EXISTS (
                      SELECT 1 FROM manacommunity.education_timetable_entries t
                      WHERE t.institution_id=m.institution_id AND t.community_id=m.community_id
                        AND t.teacher_user_id=m.user_id AND t.active=TRUE AND t.day_of_week=?
                        AND t.starts_at<? AND t.ends_at>?
                  )
                  AND NOT EXISTS (
                      SELECT 1 FROM manacommunity.education_leave_requests lr
                      WHERE lr.institution_id=m.institution_id AND lr.community_id=m.community_id
                        AND lr.user_id=m.user_id AND lr.leave_type='STAFF_LEAVE' AND lr.status='APPROVED'
                        AND ? BETWEEN lr.starts_on AND lr.ends_on
                  )
                  AND NOT EXISTS (
                      SELECT 1 FROM manacommunity.education_teacher_substitutions s
                      JOIN manacommunity.education_timetable_entries st ON st.id=s.timetable_entry_id
                      WHERE s.institution_id=m.institution_id AND s.community_id=m.community_id
                        AND s.substitute_teacher_user_id=m.user_id AND s.substitution_date=? AND s.status IN ('ASSIGNED','ACCEPTED')
                        AND st.starts_at<? AND st.ends_at>?
                  )
                ORDER BY u.full_name,m.user_id
                """,institutionId,cid,excludeTeacherUserId,excludeTeacherUserId,dayOfWeek,end,start,targetDate,targetDate,end,start);
    }

    @Transactional
    public Map<String,Object> assignSubstitution(UserPrincipal actor,long institutionId,Map<String,Object>b) {
        long cid=community(actor);requireAdmin(actor,institutionId);
        long entryId=number(b,"timetableEntryId"), subTeacher=number(b,"substituteTeacherUserId");
        LocalDate subDate=date(b,"substitutionDate");
        Map<String,Object> entry=one("SELECT * FROM manacommunity.education_timetable_entries WHERE id=? AND institution_id=? AND community_id=? AND active=TRUE",entryId,institutionId,cid);
        Integer isTeacher=jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_institution_members WHERE institution_id=? AND community_id=? AND user_id=? AND role='TEACHER' AND status='ACTIVE'",Integer.class,institutionId,cid,subTeacher);
        if(isTeacher==null||isTeacher==0)throw bad("substituteTeacherUserId must have active TEACHER membership");
        long absentTeacher=((Number)entry.get("teacher_user_id")).longValue();
        if(absentTeacher==subTeacher)throw bad("Substitute teacher cannot be the same as assigned teacher");
        Long leaveId=nullableNumber(b,"leaveRequestId");
        Long id=insertId("INSERT INTO manacommunity.education_teacher_substitutions(institution_id,community_id,leave_request_id,timetable_entry_id,substitution_date,absent_teacher_user_id,substitute_teacher_user_id,notes,assigned_by) VALUES (?,?,?,?,?,?,?,?,?) ON CONFLICT (timetable_entry_id,substitution_date) DO UPDATE SET substitute_teacher_user_id=EXCLUDED.substitute_teacher_user_id,notes=EXCLUDED.notes,assigned_by=EXCLUDED.assigned_by,status='ASSIGNED' RETURNING id",
                institutionId,cid,leaveId,entryId,Date.valueOf(subDate),absentTeacher,subTeacher,b.get("notes"),user(actor));
        return one("SELECT * FROM manacommunity.education_teacher_substitutions WHERE id=? AND community_id=?",id,cid);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> substitutions(UserPrincipal actor,long institutionId) {
        long cid=community(actor);requireMember(actor,institutionId,false);
        return jdbc.queryForList("""
                SELECT s.*,te.day_of_week,te.starts_at,te.ends_at,te.room,c.name AS course_name,sec.name AS section_name,
                       ua.full_name AS absent_teacher_name,us.full_name AS substitute_teacher_name
                FROM manacommunity.education_teacher_substitutions s
                JOIN manacommunity.education_timetable_entries te ON te.id=s.timetable_entry_id
                JOIN manacommunity.education_courses c ON c.id=te.course_id
                JOIN manacommunity.education_sections sec ON sec.id=te.section_id
                LEFT JOIN manacommunity.app_user ua ON ua.id=s.absent_teacher_user_id
                LEFT JOIN manacommunity.app_user us ON us.id=s.substitute_teacher_user_id
                WHERE s.institution_id=? AND s.community_id=?
                ORDER BY s.substitution_date DESC,s.id DESC
                """,institutionId,cid);
    }

    /** Bulk Academic-Year Student Promotion or Graduation (V630). */
    @Transactional
    public Map<String,Object> promoteStudents(UserPrincipal actor,long institutionId,Map<String,Object> b) {
        long cid=community(actor);requireAdmin(actor,institutionId);long uid=user(actor);
        long fromYear=number(b,"fromAcademicYearId"), fromSection=number(b,"fromSectionId");
        String mode=value(b,"mode","PROMOTE").toUpperCase(Locale.ROOT);
        if(!Set.of("PROMOTE","GRADUATE").contains(mode))throw bad("mode must be PROMOTE or GRADUATE");
        Long toYear=null, toSection=null, toBranch=null;
        if("PROMOTE".equals(mode)) {
            toYear=number(b,"toAcademicYearId");
            toSection=number(b,"toSectionId");
            if(fromYear==toYear&&fromSection==toSection)throw bad("Target section/year must differ from source");
            Map<String,Object> targetSec=one("SELECT id,branch_id FROM manacommunity.education_sections WHERE id=? AND institution_id=? AND community_id=? AND academic_year_id=? AND active=true",toSection,institutionId,cid,toYear);
            toBranch=nullableNumber(b,"toBranchId")==null?((Number)targetSec.get("branch_id")).longValue():number(b,"toBranchId");
        }
        Set<Long> filterIds=new HashSet<>();
        if(b.get("studentIds") instanceof Collection<?> rawIds) {
            for(Object o:rawIds) if(o instanceof Number n) filterIds.add(n.longValue());
        }
        List<Map<String,Object>> activeEnrollments=jdbc.queryForList(
                "SELECT id,student_id,branch_id FROM manacommunity.education_student_enrollments WHERE institution_id=? AND community_id=? AND academic_year_id=? AND section_id=? AND status='ACTIVE' ORDER BY student_id FOR UPDATE",
                institutionId,cid,fromYear,fromSection);
        String reason=Objects.toString(b.get("reason"),"Academic year transition");
        int promoted=0, graduated=0, skipped=0;
        List<Map<String,Object>> records=new ArrayList<>();
        for(Map<String,Object> enr:activeEnrollments) {
            long studentId=((Number)enr.get("student_id")).longValue();
            long fromEnrId=((Number)enr.get("id")).longValue();
            if(!filterIds.isEmpty()&&!filterIds.contains(studentId)) continue;
            if("GRADUATE".equals(mode)) {
                jdbc.update("UPDATE manacommunity.education_student_enrollments SET status='GRADUATED',ended_on=CURRENT_DATE,transfer_reason=? WHERE id=? AND community_id=?",reason,fromEnrId,cid);
                jdbc.update("UPDATE manacommunity.education_students SET status='GRADUATED',updated_at=NOW() WHERE id=? AND institution_id=? AND community_id=?",studentId,institutionId,cid);
                long pid=insertId("INSERT INTO manacommunity.education_student_promotions(institution_id,community_id,student_id,from_enrollment_id,to_enrollment_id,from_academic_year_id,to_academic_year_id,from_section_id,to_section_id,action,reason,promoted_by) VALUES (?,?,?,?,NULL,?,NULL,?,NULL,'GRADUATED',?,?) RETURNING id",
                        institutionId,cid,studentId,fromEnrId,fromYear,fromSection,reason,uid);
                Long alumniProfileId=null;
                if(!Boolean.FALSE.equals(b.get("autoCreateAlumni"))) {
                    List<Long> existingAlumni=jdbc.queryForList("SELECT id FROM manacommunity.education_alumni_profiles WHERE institution_id=? AND community_id=? AND student_id=?",Long.class,institutionId,cid,studentId);
                    if(existingAlumni.isEmpty()) {
                        Long alumniUserId=jdbc.queryForList("SELECT user_id FROM manacommunity.education_student_accounts WHERE institution_id=? AND community_id=? AND student_id=?",Long.class,institutionId,cid,studentId).stream().findFirst().orElse(null);
                        int gradYear=b.get("graduationYear") instanceof Number gy ? gy.intValue() : jdbc.queryForObject("SELECT COALESCE(EXTRACT(YEAR FROM ends_on)::INT, EXTRACT(YEAR FROM CURRENT_DATE)::INT) FROM manacommunity.education_academic_years WHERE id=? AND institution_id=? AND community_id=?",Integer.class,fromYear,institutionId,cid);
                        String courseName=b.get("courseName")!=null?b.get("courseName").toString():jdbc.queryForList("SELECT c.name FROM manacommunity.education_sections sec JOIN manacommunity.education_classes c ON c.id=sec.class_id AND c.community_id=sec.community_id WHERE sec.id=? AND sec.community_id=?",String.class,fromSection,cid).stream().findFirst().orElse(null);
                        alumniProfileId=insertId("INSERT INTO manacommunity.education_alumni_profiles(institution_id,community_id,student_id,alumni_user_id,graduation_year,qualification,course_name,visibility,available_to_mentor,status,created_by) VALUES (?,?,?,?,?,?,?,'INSTITUTION',FALSE,'ACTIVE',?) RETURNING id",
                                institutionId,cid,studentId,alumniUserId,gradYear,b.get("qualification"),courseName,uid);
                    } else {
                        alumniProfileId=existingAlumni.get(0);
                    }
                }
                graduated++;
                Map<String,Object> rec=new LinkedHashMap<>();
                rec.put("promotionId",pid);
                rec.put("studentId",studentId);
                rec.put("action","GRADUATED");
                if(alumniProfileId!=null) rec.put("alumniProfileId",alumniProfileId);
                records.add(rec);
            } else {
                Integer already=jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_student_enrollments WHERE student_id=? AND academic_year_id=? AND status='ACTIVE' AND community_id=?",Integer.class,studentId,toYear,cid);
                if(already!=null&&already>0) { skipped++; continue; }
                jdbc.update("UPDATE manacommunity.education_student_enrollments SET status='PROMOTED',ended_on=CURRENT_DATE,transfer_reason=? WHERE id=? AND community_id=?",reason,fromEnrId,cid);
                long newEnrId=insertId("INSERT INTO manacommunity.education_student_enrollments(institution_id,community_id,student_id,branch_id,section_id,academic_year_id,status,enrolled_on,created_by) VALUES (?,?,?,?,?,?,'ACTIVE',CURRENT_DATE,?) RETURNING id",
                        institutionId,cid,studentId,toBranch,toSection,toYear,uid);
                jdbc.update("UPDATE manacommunity.education_students SET branch_id=?,updated_at=NOW() WHERE id=? AND institution_id=? AND community_id=?",toBranch,studentId,institutionId,cid);
                long pid=insertId("INSERT INTO manacommunity.education_student_promotions(institution_id,community_id,student_id,from_enrollment_id,to_enrollment_id,from_academic_year_id,to_academic_year_id,from_section_id,to_section_id,action,reason,promoted_by) VALUES (?,?,?,?,?,?,?,?,?,'PROMOTED',?,?) RETURNING id",
                        institutionId,cid,studentId,fromEnrId,newEnrId,fromYear,toYear,fromSection,toSection,reason,uid);
                promoted++;
                records.add(Map.of("promotionId",pid,"studentId",studentId,"toEnrollmentId",newEnrId,"action","PROMOTED"));
            }
        }
        return Map.of("mode",mode,"promotedCount",promoted,"graduatedCount",graduated,"skippedCount",skipped,"records",records);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> promotions(UserPrincipal actor,long institutionId) {
        long cid=community(actor);requireMember(actor,institutionId,false);
        return jdbc.queryForList("""
                SELECT p.*,s.admission_number,s.given_name,s.family_name,
                       fy.name AS from_year_name,ty.name AS to_year_name,
                       fs.name AS from_section_name,ts.name AS to_section_name
                FROM manacommunity.education_student_promotions p
                JOIN manacommunity.education_students s ON s.id=p.student_id
                LEFT JOIN manacommunity.education_academic_years fy ON fy.id=p.from_academic_year_id
                LEFT JOIN manacommunity.education_academic_years ty ON ty.id=p.to_academic_year_id
                LEFT JOIN manacommunity.education_sections fs ON fs.id=p.from_section_id
                LEFT JOIN manacommunity.education_sections ts ON ts.id=p.to_section_id
                WHERE p.institution_id=? AND p.community_id=?
                ORDER BY p.promoted_at DESC,p.id DESC LIMIT 200
                """,institutionId,cid);
    }

    /** Parses Excel (.xlsx/.xls via poi-ooxml) or CSV (.csv) student rosters and bulk-imports them. */
    @Transactional
    public Map<String,Object> bulkImportStudentsFile(UserPrincipal actor,long institutionId,long branchId,org.springframework.web.multipart.MultipartFile file) {
        community(actor);requireAdmin(actor,institutionId);
        if(file==null||file.isEmpty())throw bad("Upload a non-empty .xlsx, .xls, or .csv file");
        String filename=Objects.toString(file.getOriginalFilename(),"").toLowerCase(Locale.ROOT);
        List<Map<String,Object>> rows=new ArrayList<>();
        try(java.io.InputStream in=file.getInputStream()) {
            if(filename.endsWith(".xlsx")||filename.endsWith(".xls")) {
                org.apache.poi.ss.usermodel.DataFormatter fmt=new org.apache.poi.ss.usermodel.DataFormatter();
                try(org.apache.poi.ss.usermodel.Workbook wb=org.apache.poi.ss.usermodel.WorkbookFactory.create(in)) {
                    org.apache.poi.ss.usermodel.Sheet sheet=wb.getNumberOfSheets()>0?wb.getSheetAt(0):null;
                    if(sheet==null)throw bad("Workbook has no sheets");
                    org.apache.poi.ss.usermodel.Row headerRow=sheet.getRow(sheet.getFirstRowNum());
                    if(headerRow==null)throw bad("Spreadsheet is missing a header row");
                    List<String> headers=new ArrayList<>();
                    for(int c=0;c<headerRow.getLastCellNum();c++) headers.add(normalizeHeader(fmt.formatCellValue(headerRow.getCell(c))));
                    for(int r=sheet.getFirstRowNum()+1;r<=sheet.getLastRowNum();r++) {
                        org.apache.poi.ss.usermodel.Row row=sheet.getRow(r);
                        if(row==null)continue;
                        Map<String,Object> mapped=new LinkedHashMap<>();
                        mapped.put("branchId",branchId);
                        for(int c=0;c<headers.size();c++) {
                            String val=fmt.formatCellValue(row.getCell(c)).trim();
                            if(!val.isEmpty()) putMappedStudentField(mapped,headers.get(c),val);
                        }
                        if(mapped.containsKey("admissionNumber")&&mapped.containsKey("givenName")) rows.add(mapped);
                    }
                }
            } else {
                String text=new String(in.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
                String[] lines=text.replace("\r\n","\n").replace("\r","\n").split("\n");
                if(lines.length<2)throw bad("CSV must include header row and at least one student row");
                List<String> headers=parseCsvLine(lines[0]).stream().map(this::normalizeHeader).toList();
                for(int i=1;i<lines.length;i++) {
                    if(lines[i].isBlank())continue;
                    List<String> cols=parseCsvLine(lines[i]);
                    Map<String,Object> mapped=new LinkedHashMap<>();
                    mapped.put("branchId",branchId);
                    for(int c=0;c<Math.min(headers.size(),cols.size());c++) {
                        String val=cols.get(c).trim();
                        if(!val.isEmpty()) putMappedStudentField(mapped,headers.get(c),val);
                    }
                    if(mapped.containsKey("admissionNumber")&&mapped.containsKey("givenName")) rows.add(mapped);
                }
            }
        } catch(ResponseStatusException ex) {
            throw ex;
        } catch(Exception ex) {
            throw bad("Failed to parse student import file: "+ex.getMessage());
        }
        if(rows.isEmpty())throw bad("No valid rows found (columns admissionNumber and givenName are required)");
        return bulkImportStudents(actor,institutionId,rows);
    }

    private String normalizeHeader(String raw){return raw==null?"":raw.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]","");}
    private void putMappedStudentField(Map<String,Object> row,String key,String val) {
        switch(key) {
            case "admissionnumber","admissionno","admno","rollno" -> row.put("admissionNumber",val);
            case "givenname","firstname","studentname","name" -> row.put("givenName",val);
            case "familyname","lastname","surname" -> row.put("familyName",val);
            case "email","emailaddress" -> row.put("email",val);
            case "phone","mobile","phonenumber" -> row.put("phone",val);
            case "admissiondate","dateofadmission" -> row.put("admissionDate",val);
            default -> {}
        }
    }
    private List<String> parseCsvLine(String line) {
        List<String> out=new ArrayList<>();
        StringBuilder cur=new StringBuilder();
        boolean inQuotes=false;
        for(int i=0;i<line.length();i++) {
            char ch=line.charAt(i);
            if(ch=='"') {
                if(inQuotes&&i+1<line.length()&&line.charAt(i+1)=='"') { cur.append('"'); i++; }
                else inQuotes=!inQuotes;
            } else if(ch==','&&!inQuotes) {
                out.add(cur.toString()); cur.setLength(0);
            } else cur.append(ch);
        }
        out.add(cur.toString());
        return out;
    }

    /** Public School Directory: verified non-PII institutions for discovery and comparison (no auth required). */
    @Transactional(readOnly=true)
    public List<Map<String,Object>> listPublicInstitutions(String city, String search) {
        String cityTerm = city == null ? "" : city.trim().toLowerCase(Locale.ROOT);
        String qTerm = search == null ? "" : search.trim().toLowerCase(Locale.ROOT);
        List<Map<String,Object>> rows = jdbc.queryForList(
                "SELECT id, code, name, institution_type, board, address, status "
                        + "FROM manacommunity.education_institutions "
                        + "WHERE status = 'VERIFIED' ORDER BY name ASC LIMIT 200");
        List<Map<String,Object>> result = new ArrayList<>();
        for (Map<String,Object> row : rows) {
            String name = row.get("name") != null ? row.get("name").toString() : "";
            String code = row.get("code") != null ? row.get("code").toString() : "";
            String board = row.get("board") != null ? row.get("board").toString() : "";
            String address = row.get("address") != null ? row.get("address").toString() : "";
            if (!cityTerm.isEmpty() && !address.toLowerCase(Locale.ROOT).contains(cityTerm)) continue;
            if (!qTerm.isEmpty()
                    && !name.toLowerCase(Locale.ROOT).contains(qTerm)
                    && !code.toLowerCase(Locale.ROOT).contains(qTerm)
                    && !board.toLowerCase(Locale.ROOT).contains(qTerm)
                    && !address.toLowerCase(Locale.ROOT).contains(qTerm)) {
                continue;
            }
            Map<String,Object> out = new LinkedHashMap<>();
            out.put("id", row.get("id"));
            out.put("code", code);
            out.put("name", name);
            out.put("institutionType", row.get("institution_type"));
            out.put("board", board);
            out.put("address", address);
            out.put("micrositePath", "/education/school/" + code);
            out.put("applyPath", "/education/apply/" + code);
            result.add(out);
        }
        return result;
    }

    /** Public Admission Portal: verified institution lookup by code (no auth required). */
    @Transactional(readOnly=true)
    public Map<String,Object> publicInstitutionByCode(String code) {
        if(code==null||code.isBlank())throw bad("Institution code is required");
        List<Map<String,Object>> inst=jdbc.queryForList("SELECT * FROM manacommunity.education_public_institution_by_code(?)",code.trim());
        if(inst.isEmpty())throw notFound("Verified institution not found");
        List<Map<String,Object>> branches=jdbc.queryForList("SELECT * FROM manacommunity.education_public_institution_branches(?)",code.trim());
        Map<String,Object> out=new LinkedHashMap<>(inst.get(0));
        out.put("branches",branches);
        return out;
    }

    /** Public Admission Portal: submit anonymous enquiry/application via V630 SECURITY DEFINER helper. */
    @Transactional
    public Map<String,Object> submitPublicEnquiry(String code,Map<String,Object> b) {
        if(code==null||code.isBlank())throw bad("Institution code is required");
        String applicant=required(b,"applicantName");
        String enquiryCode="PUB-"+code.trim().toUpperCase(Locale.ROOT)+"-"+UUID.randomUUID().toString().substring(0,6).toUpperCase(Locale.ROOT);
        Long branchId=nullableNumber(b,"branchId");
        try {
            return jdbc.queryForMap(
                    "SELECT * FROM manacommunity.education_submit_public_enquiry(?,?,?,?,?,?,?,?,?,?)",
                    code.trim(),branchId,enquiryCode,applicant,b.get("guardianName"),b.get("phone"),b.get("email"),
                    b.get("targetClassName"),value(b,"source","PUBLIC_PORTAL"),b.get("notes"));
        } catch(Exception ex) {
            throw bad("Could not submit admission enquiry: "+ex.getMessage());
        }
    }

    /** 1-click Enquiry -> Student conversion (with optional direct admission into section & academic year). */
    @Transactional
    public Map<String,Object> convertEnquiryToStudent(UserPrincipal actor,long institutionId,long enquiryId,Map<String,Object> b) {
        long cid=community(actor);requireAdmin(actor,institutionId);long uid=user(actor);
        Map<String,Object> enq=one("SELECT * FROM manacommunity.education_admission_enquiries WHERE id=? AND institution_id=? AND community_id=? FOR UPDATE",enquiryId,institutionId,cid);
        if(enq.get("converted_student_id")!=null)throw bad("Enquiry has already been converted to student #"+enq.get("converted_student_id"));
        long branchId=nullableNumber(b,"branchId")==null?((Number)enq.get("branch_id")).longValue():number(b,"branchId");
        String fullName=Objects.toString(enq.get("applicant_name"),"").trim();
        String[] parts=fullName.split("\\s+",2);
        String given=value(b,"givenName",parts.length>0&&!parts[0].isBlank()?parts[0]:fullName);
        String family=b.get("familyName")!=null?b.get("familyName").toString():(parts.length>1?parts[1]:null);
        String admNo=value(b,"admissionNumber","ADM-"+institutionId+"-"+enquiryId);
        long studentId=insertId("INSERT INTO manacommunity.education_students(institution_id,community_id,branch_id,admission_number,given_name,family_name,email,phone,admission_date,created_by) VALUES (?,?,?,?,?,?,?,?,CURRENT_DATE,?) RETURNING id",
                institutionId,cid,branchId,admNo,given,family,enq.get("email"),enq.get("phone"),uid);
        jdbc.update("UPDATE manacommunity.education_students SET student_code=? WHERE id=? AND institution_id=? AND community_id=?","STU-"+institutionId+"-"+studentId,studentId,institutionId,cid);
        Map<String,Object> enrollment=null;
        Long sectionId=nullableNumber(b,"sectionId"), yearId=nullableNumber(b,"academicYearId");
        if(sectionId!=null&&yearId!=null) {
            enrollment=admit(actor,institutionId,studentId,Map.of("branchId",branchId,"sectionId",sectionId,"academicYearId",yearId));
        }
        jdbc.update("UPDATE manacommunity.education_admission_enquiries SET status='ADMITTED',converted_student_id=?,updated_at=NOW() WHERE id=? AND institution_id=? AND community_id=?",
                studentId,enquiryId,institutionId,cid);
        Map<String,Object> student=one("SELECT * FROM manacommunity.education_students WHERE id=? AND community_id=?",studentId,cid);
        Map<String,Object> out=new LinkedHashMap<>();
        out.put("enquiryId",enquiryId);
        out.put("student",student);
        if(enrollment!=null) out.put("enrollment",enrollment);
        return out;
    }

    /** Public Institution Micro-site (Guest View) reusing horizontal Mana Events, Ticketing, Gallery & Sports (V631). */
    @Transactional(readOnly=true)
    public Map<String,Object> publicInstitutionMicrosite(String code) {
        Map<String,Object> institution=publicInstitutionByCode(code);
        String trimmed=code.trim();
        List<Map<String,Object>> courses=jdbc.queryForList("SELECT * FROM manacommunity.education_public_microsite_courses(?)",trimmed);
        List<Map<String,Object>> events=jdbc.queryForList("SELECT * FROM manacommunity.education_public_microsite_events(?)",trimmed);
        List<Map<String,Object>> gallery=jdbc.queryForList("SELECT * FROM manacommunity.education_public_microsite_gallery(?)",trimmed);
        List<Map<String,Object>> sports=jdbc.queryForList("SELECT * FROM manacommunity.education_public_microsite_sports(?)",trimmed);
        List<Map<String,Object>> statsRows=jdbc.queryForList("SELECT * FROM manacommunity.education_public_microsite_stats(?)",trimmed);
        Map<String,Object> stats=statsRows.isEmpty()?Map.of("branches_count",0,"courses_count",0,"events_count",0,"sports_count",0,"alumni_count",0):statsRows.get(0);
        Map<String,Object> out=new LinkedHashMap<>();
        out.put("institution",institution);
        out.put("stats",stats);
        out.put("courses",courses);
        out.put("events",events);
        out.put("gallery",gallery);
        out.put("sports",sports);
        out.put("applyPath","/education/apply/"+trimmed);
        out.put("micrositePath","/education/school/"+trimmed);
        return out;
    }

    /** Module-Level SaaS Feature Gating status & overrides (V631). */
    @Transactional(readOnly=true)
    public Map<String,Object> institutionModules(UserPrincipal actor,long institutionId) {
        long cid=community(actor);requireMember(actor,institutionId,false);
        if(moduleGate!=null) return moduleGate.resolvedModules(institutionId,cid);
        return Map.of("institutionId",institutionId,"planCode","FREE_PILOT","enabledModules",EducationModuleGateService.ALL_MODULES,"allModules",EducationModuleGateService.ALL_MODULES,"moduleOverrides",Map.of());
    }

    @Transactional
    public Map<String,Object> updateModuleOverrides(UserPrincipal actor,long institutionId,Map<String,Object> body) {
        long cid=community(actor);requireAdmin(actor,institutionId);
        if(moduleGate==null)throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Module gate service unavailable");
        return moduleGate.updateOverrides(actor,institutionId,cid,body);
    }

    private void addGuardians(UserPrincipal actor,long institutionId,long studentId,Object raw) {
        if(raw==null)return; long cid=community(actor);
        for(Object value:(List<?>)raw){long guardian=((Number)value).longValue(); if(users.findById(guardian).filter(u->u.getCommunity()!=null&&Objects.equals(u.getCommunity().getId(),cid)).isEmpty())throw bad("Guardian must belong to this community");jdbc.update("INSERT INTO manacommunity.education_student_guardians(institution_id,community_id,student_id,guardian_user_id,relationship,created_by) VALUES (?,?,?,?,'GUARDIAN',?)",institutionId,cid,studentId,guardian,user(actor));}
    }
    private void requireAdmin(UserPrincipal p,long institutionId){ requireMember(p,institutionId,true); }
    private void requireMember(UserPrincipal p,long institutionId,boolean admin){long cid=community(p);if(hasAuthority(p,"ROLE_SUPER_ADMIN","SUPER_ADMIN"))return;String sql="SELECT role FROM manacommunity.education_institution_members WHERE institution_id=? AND community_id=? AND user_id=? AND status='ACTIVE'";String role;try{role=jdbc.queryForObject(sql,String.class,institutionId,cid,user(p));}catch(Exception e){throw forbidden("Active institution membership is required");}if(admin&&!Set.of("OWNER","ADMIN","PRINCIPAL").contains(role))throw forbidden("Institution administrator role is required");}
    private boolean hasAuthority(UserPrincipal p,String... names){Set<String>a=p.getAuthorities().stream().map(x->x.getAuthority().toUpperCase(Locale.ROOT)).collect(Collectors.toSet());for(String n:names)if(a.contains(n))return true;return false;}
    private long community(UserPrincipal p){if(p==null||p.getCommunityId()==null)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"An active community context is required");return p.getCommunityId();}
    private long user(UserPrincipal p){if(p==null||p.getId()==null)throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Authentication required");return p.getId();}
    private Long insertId(String sql,Object...args){return jdbc.queryForObject(sql,Long.class,args);}
    private Map<String,Object> one(String sql,Object...args){try{return jdbc.queryForMap(sql,args);}catch(org.springframework.dao.EmptyResultDataAccessException e){throw notFound("Education record not found");}}
    private String required(Map<String,Object>b,String k){Object v=b.get(k);if(v==null||v.toString().isBlank())throw bad(k+" is required");return v.toString().trim();}
    private String value(Map<String,Object>b,String k,String d){Object v=b.get(k);return v==null||v.toString().isBlank()?d:v.toString().trim();}
    private long number(Map<String,Object>b,String k){Object v=b.get(k);if(!(v instanceof Number n))throw bad(k+" is required and must be numeric");return n.longValue();}
    private Long nullableNumber(Map<String,Object>b,String k){Object v=b.get(k);return v==null?null:((Number)v).longValue();}
    private int optionalInt(Map<String,Object>b,String k,int d){Object v=b.get(k);return v==null?d:((Number)v).intValue();}
    private LocalDate date(Map<String,Object>b,String k){Date d=nullableDate(b,k);if(d==null)throw bad(k+" is required");return d.toLocalDate();}
    private Date nullableDate(Map<String,Object>b,String k){Object v=b.get(k);if(v==null||v.toString().isBlank())return null;try{return Date.valueOf(LocalDate.parse(v.toString()));}catch(Exception e){throw bad(k+" must be an ISO date");}}
    private Timestamp timestamp(Map<String,Object>b,String k){try{return Timestamp.from(OffsetDateTime.parse(required(b,k)).toInstant());}catch(Exception e){throw bad(k+" must be an ISO-8601 timestamp with offset");}}
    private List<UUID> uuidList(Object raw){if(!(raw instanceof Collection<?> c))return List.of();try{return c.stream().map(v->UUID.fromString(v.toString())).toList();}catch(Exception e){throw bad("mediaIds must contain UUIDs");}}
    private ResponseStatusException bad(String m){return new ResponseStatusException(HttpStatus.BAD_REQUEST,m);}
    private ResponseStatusException forbidden(String m){return new ResponseStatusException(HttpStatus.FORBIDDEN,m);}
    private ResponseStatusException notFound(String m){return new ResponseStatusException(HttpStatus.NOT_FOUND,m);}
}
