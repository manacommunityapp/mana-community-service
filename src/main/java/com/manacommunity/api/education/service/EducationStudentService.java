package com.manacommunity.api.education.service;

import com.manacommunity.api.media.entity.MediaModule;
import com.manacommunity.api.media.repository.MediaRepository;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.Date;
import java.time.LocalDate;
import java.util.*;

/** Student profile, family, identity, records, attendance and parent communication workflows. */
@Service
@RequiredArgsConstructor
public class EducationStudentService {
    private final JdbcTemplate jdbc;
    private final AppUserRepository users;
    private final MediaRepository media;
    private final EducationDashboardService dashboard;
    private final SecureRandom secureRandom = new SecureRandom();

    @Transactional(readOnly=true)
    public Map<String,Object> profile(UserPrincipal actor,long institutionId,long studentId) {
        long cid=community(actor);Map<String,Object> student=student(institutionId,studentId,cid);
        if(!isStaff(actor,institutionId) && !isGuardian(actor,studentId,cid) && !isAssignedTeacher(actor,studentId,cid))throw forbidden("You cannot access this student profile");
        return student;
    }

    @Transactional
    public Map<String,Object> updateProfile(UserPrincipal actor,long institutionId,long studentId,Map<String,Object> body) {
        long cid=community(actor);requireAdmin(actor,institutionId);student(institutionId,studentId,cid);
        Map<String,String> fields=Map.ofEntries(Map.entry("givenName","given_name"),Map.entry("familyName","family_name"),Map.entry("preferredName","preferred_name"),Map.entry("email","email"),Map.entry("phone","phone"),Map.entry("address","address"),Map.entry("nationality","nationality"),Map.entry("bloodGroup","blood_group"),Map.entry("gender","gender"),Map.entry("emergencyContactName","emergency_contact_name"),Map.entry("emergencyContactPhone","emergency_contact_phone"));
        List<String> sets=new ArrayList<>();List<Object> args=new ArrayList<>();
        for(var e:fields.entrySet())if(body.containsKey(e.getKey())){sets.add(e.getValue()+"=?");args.add(body.get(e.getKey()));}
        if(body.containsKey("dateOfBirth")){sets.add("date_of_birth=?");args.add(optionalDate(body,"dateOfBirth"));}
        if(body.containsKey("photoMediaId")){
            Object raw=body.get("photoMediaId");
            if(raw==null){sets.add("photo_media_id=NULL");}
            else {UUID photo=parseUuid(raw,"photoMediaId");var file=media.findByExternalIdAndCommunityIdAndDeletedFalse(photo,cid).orElseThrow(()->bad("Photo media not found in this community"));if(file.getModule()!=MediaModule.EDUCATION||!studentModuleId(studentId).equals(file.getModuleId())||!Objects.equals(file.getUploadedBy(),user(actor)))throw bad("Student photo must be uploaded for this student by this user");sets.add("photo_media_id=?");args.add(photo);}
        }
        if(!sets.isEmpty()){sets.add("profile_updated_at=NOW()");args.add(studentId);args.add(institutionId);args.add(cid);jdbc.update("UPDATE manacommunity.education_students SET "+String.join(",",sets)+" WHERE id=? AND institution_id=? AND community_id=?",args.toArray());}
        return student(institutionId,studentId,cid);
    }

    @Transactional
    public Map<String,Object> addGuardian(UserPrincipal actor,long institutionId,long studentId,Map<String,Object> body) {
        long cid=community(actor);requireAdmin(actor,institutionId);student(institutionId,studentId,cid);long guardian=number(body,"guardianUserId");
        if(users.findById(guardian).filter(u->u.getCommunity()!=null&&Objects.equals(u.getCommunity().getId(),cid)).isEmpty())throw bad("Guardian must belong to this community");
        String relationship=required(body,"relationship");
        boolean primary=Boolean.TRUE.equals(body.get("primaryContact"));if(primary)jdbc.update("UPDATE manacommunity.education_student_guardians SET is_primary_contact=false,updated_at=NOW() WHERE student_id=? AND community_id=?",studentId,cid);
        jdbc.update("INSERT INTO manacommunity.education_student_guardians(institution_id,community_id,student_id,guardian_user_id,relationship,is_primary_contact,pickup_authorized,portal_access,status,created_by) VALUES (?,?,?,?,?,?,?,?, 'PENDING', ?) ON CONFLICT (student_id,guardian_user_id) DO UPDATE SET relationship=EXCLUDED.relationship,is_primary_contact=EXCLUDED.is_primary_contact,pickup_authorized=EXCLUDED.pickup_authorized,portal_access=EXCLUDED.portal_access,status=CASE WHEN manacommunity.education_student_guardians.status='ACTIVE' THEN 'ACTIVE' ELSE 'PENDING' END,updated_at=NOW()",
                institutionId,cid,studentId,guardian,relationship,primary,Boolean.TRUE.equals(body.get("pickupAuthorized")),!Boolean.FALSE.equals(body.get("portalAccess")),user(actor));
        return jdbc.queryForMap("SELECT * FROM manacommunity.education_student_guardians WHERE student_id=? AND community_id=? AND guardian_user_id=?",studentId,cid,guardian);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> guardians(UserPrincipal actor,long institutionId,long studentId) {
        long cid=community(actor);requireAdmin(actor,institutionId);student(institutionId,studentId,cid);
        return jdbc.queryForList("SELECT g.*,u.full_name AS guardian_name,u.email AS guardian_email,u.phone AS guardian_phone FROM manacommunity.education_student_guardians g JOIN manacommunity.app_user u ON u.id=g.guardian_user_id WHERE g.institution_id=? AND g.community_id=? AND g.student_id=? ORDER BY g.is_primary_contact DESC,g.id",institutionId,cid,studentId);
    }

    @Transactional
    public Map<String,Object> guardianConsent(UserPrincipal actor,long institutionId,long studentId,long guardianId,String decision) {
        long cid=community(actor);if(user(actor)!=guardianId)throw forbidden("Only the linked guardian can respond to the relationship request");
        String next=decision.toUpperCase(Locale.ROOT);if(!Set.of("ACCEPT","DECLINE","REVOKE").contains(next))throw bad("decision must be ACCEPT, DECLINE, or REVOKE");
        Map<String,Object> link=jdbc.queryForMap("SELECT * FROM manacommunity.education_student_guardians WHERE institution_id=? AND community_id=? AND student_id=? AND guardian_user_id=? FOR UPDATE",institutionId,cid,studentId,guardianId);
        String current=String.valueOf(link.get("status"));if(!Set.of("PENDING","ACTIVE").contains(current))throw bad("This guardian relationship can no longer be changed");
        String status=next.equals("ACCEPT")?"ACTIVE":next.equals("DECLINE")?"DECLINED":"REVOKED";
        if(next.equals("REVOKE")&&!"ACTIVE".equals(current))throw bad("Only an active guardian relationship can be revoked");
        jdbc.update("UPDATE manacommunity.education_student_guardians SET status=?,consented_at=CASE WHEN ?='ACTIVE' THEN NOW() ELSE NULL END,updated_at=NOW() WHERE id=? AND community_id=?",status,status,link.get("id"),cid);
        return jdbc.queryForMap("SELECT * FROM manacommunity.education_student_guardians WHERE id=? AND community_id=?",link.get("id"),cid);
    }

    private static final Set<String> VAULT_DOCUMENT_TYPES = Set.of(
            "BIRTH_CERTIFICATE", "TRANSFER_CERTIFICATE", "MEDICAL",
            "PHOTO", "ACADEMIC_CERTIFICATE", "ADMISSION", "OTHER"
    );

    @Transactional(readOnly=true)
    public List<Map<String,Object>> children(UserPrincipal actor) {
        return jdbc.queryForList("SELECT * FROM manacommunity.education_parent_children_directory(?)", user(actor));
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> childAttendance(UserPrincipal actor, long studentId) {
        return jdbc.queryForList("SELECT * FROM manacommunity.education_parent_child_attendance(?,?)", user(actor), studentId);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> childAcademics(UserPrincipal actor, long studentId) {
        return jdbc.queryForList("SELECT * FROM manacommunity.education_parent_child_academics(?,?)", user(actor), studentId);
    }

    @Transactional(readOnly=true)
    public Map<String,Object> childFees(UserPrincipal actor, long studentId) {
        long uid = user(actor);
        List<Map<String,Object>> invoices = jdbc.queryForList(
                "SELECT * FROM manacommunity.education_parent_child_fee_invoices(?,?)", uid, studentId);
        List<Map<String,Object>> payments = jdbc.queryForList(
                "SELECT * FROM manacommunity.education_parent_child_fee_payments(?,?)", uid, studentId);
        return Map.of("invoices", invoices, "payments", payments);
    }

    @Transactional
    public Map<String,Object> issueIdCard(UserPrincipal actor,long institutionId,long studentId,Map<String,Object> body) {
        long cid=community(actor);requireAdmin(actor,institutionId);Map<String,Object>s=student(institutionId,studentId,cid);
        jdbc.update("UPDATE manacommunity.education_student_id_cards SET status='REVOKED',revoked_at=NOW() WHERE student_id=? AND community_id=? AND status='ACTIVE'",studentId,cid);
        byte[] random=new byte[32];secureRandom.nextBytes(random);String token=Base64.getUrlEncoder().withoutPadding().encodeToString(random);String hash=sha256(token);
        String cardNo=String.valueOf(s.get("student_code"));Date expiry=optionalDate(body,"expiresOn");if(expiry!=null&&!expiry.toLocalDate().isAfter(LocalDate.now()))throw bad("expiresOn must be in the future");
        Long id=jdbc.queryForObject("INSERT INTO manacommunity.education_student_id_cards(institution_id,community_id,student_id,card_number,token_hash,expires_at,issued_by) VALUES (?,?,?,?,?,?,?) RETURNING id",Long.class,institutionId,cid,studentId,cardNo,hash,expiry,user(actor));
        Map<String,Object> card=jdbc.queryForMap("SELECT id,student_id,card_number,status,issued_at,expires_at FROM manacommunity.education_student_id_cards WHERE id=? AND community_id=?",id,cid);
        card.put("verificationToken",token);return card;
    }

    @Transactional(readOnly=true)
    public Map<String,Object> idCard(UserPrincipal actor,long institutionId,long studentId) {
        long cid=community(actor);student(institutionId,studentId,cid);if(!isStaff(actor,institutionId)&&!isGuardian(actor,studentId,cid))throw forbidden("You cannot access this student ID card");
        return jdbc.queryForMap("SELECT id,student_id,card_number,status,issued_at,expires_at FROM manacommunity.education_student_id_cards WHERE student_id=? AND institution_id=? AND community_id=? AND status='ACTIVE' ORDER BY issued_at DESC LIMIT 1",studentId,institutionId,cid);
    }

    /** Renders a printable binary PDF student ID card for an active issued card. */
    @Transactional(readOnly=true)
    public byte[] idCardPdf(UserPrincipal actor,long institutionId,long studentId) {
        long cid=community(actor);
        Map<String,Object> s=student(institutionId,studentId,cid);
        if(!isStaff(actor,institutionId)&&!isGuardian(actor,studentId,cid))throw forbidden("You cannot access this student ID card");
        Map<String,Object> card;
        try {
            card=jdbc.queryForMap("SELECT id,card_number,status,issued_at,expires_at FROM manacommunity.education_student_id_cards WHERE student_id=? AND institution_id=? AND community_id=? AND status='ACTIVE' ORDER BY issued_at DESC LIMIT 1",studentId,institutionId,cid);
        } catch(org.springframework.dao.EmptyResultDataAccessException ex) {
            throw notFound("Active student ID card not found");
        }
        Map<String,Object> inst=jdbc.queryForMap("SELECT name,code FROM manacommunity.education_institutions WHERE id=? AND community_id=?",institutionId,cid);
        List<Map<String,Object>> branchRows=s.get("branch_id")==null?List.of():jdbc.queryForList("SELECT name FROM manacommunity.education_branches WHERE id=? AND institution_id=? AND community_id=?",s.get("branch_id"),institutionId,cid);
        String branchName=branchRows.isEmpty()?"Main Campus":Objects.toString(branchRows.get(0).get("name"),"Main Campus");
        String fullName=(Objects.toString(s.get("given_name"),"")+" "+Objects.toString(s.get("family_name"),"")).trim();
        return EducationPdfRenderer.renderDocument(
                Objects.toString(inst.get("name"),"Institution")+" - STUDENT ID CARD",
                "Card #"+Objects.toString(card.get("card_number"),"-")+" | Branch: "+branchName,
                List.of(
                        "Student Name: "+fullName,
                        "Admission No: "+Objects.toString(s.get("admission_number"),Objects.toString(s.get("student_code"),"-")),
                        "Blood Group: "+Objects.toString(s.get("blood_group"),"N/A"),
                        "Emergency Contact: "+Objects.toString(s.get("emergency_contact_name"),"-")+" ("+Objects.toString(s.get("emergency_contact_phone"),"-")+")",
                        "Card Status: "+Objects.toString(card.get("status"),"ACTIVE"),
                        "Issued At: "+Objects.toString(card.get("issued_at"),"-"),
                        "Expires On: "+Objects.toString(card.get("expires_at"),"Valid Until End of Term")
                ),
                "Official Digital ID Card | Code "+Objects.toString(inst.get("code"),"")
        );
    }

    @Transactional(readOnly=true)
    public Map<String,Object> verifyIdCard(UserPrincipal actor,String token) {
        long cid=community(actor);String hash=sha256(token);
        return jdbc.queryForMap("SELECT c.card_number,c.issued_at,c.expires_at,s.student_code,s.given_name,s.family_name,s.preferred_name,s.status AS student_status,i.name AS institution_name,b.name AS branch_name FROM manacommunity.education_student_id_cards c JOIN manacommunity.education_students s ON s.id=c.student_id AND s.institution_id=c.institution_id AND s.community_id=c.community_id JOIN manacommunity.education_institutions i ON i.id=c.institution_id AND i.community_id=c.community_id JOIN manacommunity.education_branches b ON b.id=s.branch_id AND b.institution_id=s.institution_id AND b.community_id=s.community_id WHERE c.token_hash=? AND c.community_id=? AND c.status='ACTIVE' AND (c.expires_at IS NULL OR c.expires_at>=CURRENT_DATE) AND s.status='ADMITTED'",hash,cid);
    }

    @Transactional
    public Map<String,Object> attachDocument(UserPrincipal actor,long institutionId,long studentId,Map<String,Object> body) {
        long cid=community(actor);long uid=user(actor);student(institutionId,studentId,cid);if(!isStaff(actor,institutionId)&&!isGuardian(actor,studentId,cid))throw forbidden("You cannot add documents for this student");
        UUID mediaId=parseUuid(body.get("mediaId"),"mediaId");var file=media.findByExternalIdAndCommunityIdAndDeletedFalse(mediaId,cid).orElseThrow(()->bad("Uploaded document not found"));
        if(file.getModule()!=MediaModule.EDUCATION||!studentModuleId(studentId).equals(file.getModuleId())||!Objects.equals(file.getUploadedBy(),uid))throw bad("Document must be uploaded by you for this student in the EDUCATION module");
        String docType=normalizeVaultDocType(required(body,"documentType"));
        Date expiresAt=optionalDate(body,"expiresOn");
        String issuer=body.get("issuer")==null?null:body.get("issuer").toString().trim();

        List<Map<String,Object>> prevRows=jdbc.queryForList("SELECT id,version_number FROM manacommunity.education_student_documents WHERE institution_id=? AND community_id=? AND student_id=? AND document_type=? AND is_latest=TRUE ORDER BY version_number DESC LIMIT 1",institutionId,cid,studentId,docType);
        Long prevId=prevRows.isEmpty()?null:((Number)prevRows.get(0).get("id")).longValue();
        int nextVersion=prevRows.isEmpty()?1:(((Number)prevRows.get(0).get("version_number")).intValue()+1);
        if(prevId!=null) {
            jdbc.update("UPDATE manacommunity.education_student_documents SET is_latest=FALSE WHERE institution_id=? AND community_id=? AND student_id=? AND document_type=? AND is_latest=TRUE",institutionId,cid,studentId,docType);
        }

        Long id=jdbc.queryForObject("INSERT INTO manacommunity.education_student_documents(institution_id,community_id,student_id,media_id,document_type,display_name,visibility,version_number,previous_document_id,is_latest,expires_at,issuer,uploaded_by) VALUES (?,?,?,?,?,?,?,?,?,TRUE,?,?,?) RETURNING id",
                Long.class,institutionId,cid,studentId,mediaId,docType,required(body,"displayName"),Boolean.TRUE.equals(body.get("guardianVisible"))?"GUARDIAN":"ADMIN",nextVersion,prevId,expiresAt,issuer,uid);
        logDocumentAudit(institutionId,cid,id,studentId,uid,prevId!=null?"VERSION":"UPLOAD","v"+nextVersion+(issuer!=null?" · "+issuer:""));
        return jdbc.queryForMap("SELECT * FROM manacommunity.education_student_documents WHERE id=? AND community_id=?",id,cid);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> documents(UserPrincipal actor,long institutionId,long studentId) {
        long cid=community(actor);student(institutionId,studentId,cid);boolean staff=isStaff(actor,institutionId);if(!staff&&!isGuardian(actor,studentId,cid))throw forbidden("You cannot access this student's documents");
        String sql="SELECT id,student_id,media_id,document_type,display_name,visibility,status,version_number,previous_document_id,is_latest,expires_at,issuer,(expires_at IS NOT NULL AND expires_at<CURRENT_DATE) AS expired,(expires_at IS NOT NULL AND expires_at>=CURRENT_DATE AND expires_at<=CURRENT_DATE+30) AS expiring_soon,uploaded_at,reviewed_at,review_note FROM manacommunity.education_student_documents WHERE institution_id=? AND community_id=? AND student_id=?"+(staff?"":" AND visibility='GUARDIAN' AND status='APPROVED'")+" ORDER BY is_latest DESC,uploaded_at DESC";
        return jdbc.queryForList(sql,institutionId,cid,studentId);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> documentVersions(UserPrincipal actor,long institutionId,long studentId,long documentId) {
        long cid=community(actor);student(institutionId,studentId,cid);boolean staff=isStaff(actor,institutionId);if(!staff&&!isGuardian(actor,studentId,cid))throw forbidden("You cannot access document version history");
        Map<String,Object> doc=jdbc.queryForMap("SELECT document_type FROM manacommunity.education_student_documents WHERE id=? AND institution_id=? AND community_id=? AND student_id=?",documentId,institutionId,cid,studentId);
        return jdbc.queryForList("SELECT id,document_type,display_name,media_id,version_number,previous_document_id,is_latest,status,visibility,expires_at,issuer,uploaded_by,uploaded_at,reviewed_at FROM manacommunity.education_student_documents WHERE institution_id=? AND community_id=? AND student_id=? AND document_type=?"+(staff?"":" AND visibility='GUARDIAN' AND status='APPROVED'")+" ORDER BY version_number DESC,uploaded_at DESC",institutionId,cid,studentId,doc.get("document_type"));
    }

    @Transactional
    public Map<String,Object> recordDocumentDownload(UserPrincipal actor,long institutionId,long documentId) {
        long cid=community(actor);long uid=user(actor);
        Map<String,Object> doc;
        try {
            doc=jdbc.queryForMap("SELECT * FROM manacommunity.education_student_documents WHERE id=? AND institution_id=? AND community_id=?",documentId,institutionId,cid);
        } catch (org.springframework.dao.EmptyResultDataAccessException e) {
            throw notFound("Student document not found");
        }
        long studentId=((Number)doc.get("student_id")).longValue();
        boolean staff=isStaff(actor,institutionId);
        if(!staff && !(isGuardian(actor,studentId,cid) && "GUARDIAN".equals(doc.get("visibility")) && "APPROVED".equals(doc.get("status")))) {
            throw forbidden("You do not have permission to download this document");
        }
        if(doc.get("expires_at") instanceof Date exp && exp.toLocalDate().isBefore(LocalDate.now()) && !staff) {
            throw bad("Document has expired; contact institution administrator for renewal");
        }
        logDocumentAudit(institutionId,cid,documentId,studentId,uid,"DOWNLOAD","Audited vault download");
        Map<String,Object> out=new LinkedHashMap<>(doc);
        out.put("downloadAudited",true);
        return out;
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> documentAudit(UserPrincipal actor,long institutionId,long studentId) {
        long cid=community(actor);student(institutionId,studentId,cid);
        if(!isStaff(actor,institutionId)&&!isGuardian(actor,studentId,cid))throw forbidden("You cannot access document audit logs");
        return jdbc.queryForList("""
                SELECT a.id,a.document_id,a.action,a.note,a.actor_user_id,u.full_name AS actor_name,d.document_type,d.display_name,d.version_number,a.created_at
                FROM manacommunity.education_student_document_audit a
                JOIN manacommunity.education_student_documents d ON d.id=a.document_id
                LEFT JOIN manacommunity.app_user u ON u.id=a.actor_user_id
                WHERE a.institution_id=? AND a.community_id=? AND a.student_id=?
                ORDER BY a.created_at DESC,a.id DESC LIMIT 100
                """,institutionId,cid,studentId);
    }

    @Transactional
    public Map<String,Object> reviewDocument(UserPrincipal actor,long institutionId,long documentId,Map<String,Object> body) {
        long cid=community(actor);requireAdmin(actor,institutionId);String status=required(body,"status").toUpperCase(Locale.ROOT);if(!Set.of("APPROVED","REJECTED").contains(status))throw bad("status must be APPROVED or REJECTED");
        int changed=jdbc.update("UPDATE manacommunity.education_student_documents SET status=?,review_note=?,reviewed_by=?,reviewed_at=NOW() WHERE id=? AND institution_id=? AND community_id=? AND status='PENDING'",status,body.get("reviewNote"),user(actor),documentId,institutionId,cid);if(changed==0)throw notFound("Pending student document not found");
        Map<String,Object> saved=jdbc.queryForMap("SELECT * FROM manacommunity.education_student_documents WHERE id=? AND community_id=?",documentId,cid);
        logDocumentAudit(institutionId,cid,documentId,((Number)saved.get("student_id")).longValue(),user(actor),"APPROVED".equals(status)?"APPROVE":"REJECT",Objects.toString(body.get("reviewNote"),null));
        return saved;
    }

    @Transactional
    public Map<String,Object> recordAttendance(UserPrincipal actor,long institutionId,long studentId,Map<String,Object> body) {
        long cid=community(actor);if(!canManageStudent(actor,institutionId,studentId,cid))throw forbidden("Attendance entry requires an administrator or assigned teacher");
        Map<String,Object> e;
        long enrollmentId;
        if(body.get("enrollmentId")!=null){
            enrollmentId=number(body,"enrollmentId");
            e=jdbc.queryForMap("SELECT * FROM manacommunity.education_student_enrollments WHERE id=? AND institution_id=? AND community_id=? AND student_id=? AND status='ACTIVE'",enrollmentId,institutionId,cid,studentId);
        }else{
            List<Map<String,Object>> active=jdbc.queryForList("SELECT * FROM manacommunity.education_student_enrollments WHERE institution_id=? AND community_id=? AND student_id=? AND status='ACTIVE' ORDER BY id DESC LIMIT 1",institutionId,cid,studentId);
            if(active.isEmpty())throw bad("Student does not have an active enrollment");
            e=active.get(0);
            enrollmentId=((Number)e.get("id")).longValue();
        }
        LocalDate day=optionalDate(body,"attendanceDate")==null?LocalDate.now():optionalDate(body,"attendanceDate").toLocalDate();if(day.isAfter(LocalDate.now()))throw bad("Attendance cannot be recorded for a future date");
        if(((Date)e.get("enrolled_on")).toLocalDate().isAfter(day))throw bad("Attendance date cannot predate this enrollment");
        String status=required(body,"status").toUpperCase(Locale.ROOT);if(!Set.of("PRESENT","ABSENT","LATE","EXCUSED").contains(status))throw bad("Invalid attendance status");
        List<Map<String,Object>> existing=jdbc.queryForList("SELECT id,status FROM manacommunity.education_attendance_records WHERE student_id=? AND institution_id=? AND community_id=? AND attendance_date=? AND timetable_entry_id IS NULL LIMIT 1",studentId,institutionId,cid,Date.valueOf(day));
        String prevStatus=null;
        String correctionReason=body.get("correctionReason")!=null?body.get("correctionReason").toString().trim():(body.get("reason")!=null?body.get("reason").toString().trim():"");
        if(!existing.isEmpty()){
            prevStatus=String.valueOf(existing.get(0).get("status"));
            if(day.isBefore(LocalDate.now())&&!isPrincipalOrAdmin(actor,institutionId,cid)){
                throw forbidden("Past-date attendance corrections require ADMIN or PRINCIPAL role");
            }
            if(correctionReason.isBlank()){
                throw bad("correctionReason is required to modify an existing attendance record");
            }
        }
        Long id=jdbc.queryForObject("INSERT INTO manacommunity.education_attendance_records(institution_id,community_id,student_id,enrollment_id,section_id,academic_year_id,attendance_date,status,note,recorded_by) VALUES (?,?,?,?,?,?,?,?,?,?) ON CONFLICT (student_id,attendance_date) WHERE timetable_entry_id IS NULL DO UPDATE SET enrollment_id=EXCLUDED.enrollment_id,section_id=EXCLUDED.section_id,academic_year_id=EXCLUDED.academic_year_id,status=EXCLUDED.status,note=EXCLUDED.note,recorded_by=EXCLUDED.recorded_by,recorded_at=NOW() RETURNING id",Long.class,institutionId,cid,studentId,enrollmentId,e.get("section_id"),e.get("academic_year_id"),Date.valueOf(day),status,body.get("note"),user(actor));
        if(prevStatus!=null){
            jdbc.update("INSERT INTO manacommunity.education_attendance_audit(institution_id,community_id,attendance_record_id,student_id,timetable_entry_id,attendance_date,previous_status,new_status,reason,corrected_by) VALUES (?,?,?,?,NULL,?,?,?,?,?)",
                    institutionId,cid,id,studentId,Date.valueOf(day),prevStatus,status,correctionReason,user(actor));
        }
        Map<String,Object> saved=jdbc.queryForMap("SELECT * FROM manacommunity.education_attendance_records WHERE id=? AND community_id=?",id,cid);
        if(Set.of("ABSENT","LATE").contains(status))dashboard.notifyParents(institutionId,cid,studentId,"ATTENDANCE_"+status,"Attendance update", "Student attendance recorded as "+status+" on "+day,"ATTENDANCE",id);
        return saved;
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> attendance(UserPrincipal actor,long institutionId,long studentId) {
        long cid=community(actor);student(institutionId,studentId,cid);if(!isStaff(actor,institutionId)&&!isGuardian(actor,studentId,cid))throw forbidden("You cannot access this attendance history");
        return jdbc.queryForList("SELECT a.*,s.name AS section_name,y.name AS academic_year FROM manacommunity.education_attendance_records a JOIN manacommunity.education_sections s ON s.id=a.section_id AND s.community_id=a.community_id JOIN manacommunity.education_academic_years y ON y.id=a.academic_year_id AND y.community_id=a.community_id WHERE a.institution_id=? AND a.community_id=? AND a.student_id=? ORDER BY a.attendance_date DESC",institutionId,cid,studentId);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> attendanceAudit(UserPrincipal actor,long institutionId,long studentId) {
        long cid=community(actor);student(institutionId,studentId,cid);if(!isStaff(actor,institutionId)&&!isGuardian(actor,studentId,cid))throw forbidden("You cannot access attendance audit history");
        return jdbc.queryForList("SELECT a.*,u.full_name AS corrected_by_name FROM manacommunity.education_attendance_audit a LEFT JOIN manacommunity.app_user u ON u.id=a.corrected_by WHERE a.institution_id=? AND a.community_id=? AND a.student_id=? ORDER BY a.corrected_at DESC,a.id DESC",institutionId,cid,studentId);
    }

    @Transactional
    public Map<String,Object> addAcademicRecord(UserPrincipal actor,long institutionId,long studentId,Map<String,Object> body) {
        long cid=community(actor);if(!canManageStudent(actor,institutionId,studentId,cid))throw forbidden("Academic records require an administrator or assigned teacher");Map<String,Object> student=student(institutionId,studentId,cid);if(!Set.of("ADMITTED","GRADUATED","TRANSFERRED").contains(String.valueOf(student.get("status"))))throw bad("Academic records require an admitted student");
        Long course=body.get("courseId")==null?null:number(body,"courseId");
        Long id=jdbc.queryForObject("INSERT INTO manacommunity.education_academic_records(institution_id,community_id,student_id,academic_year_id,course_id,record_type,title,grade,score,maximum_score,comments,achieved_on,recorded_by) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?) RETURNING id",Long.class,institutionId,cid,studentId,number(body,"academicYearId"),course,required(body,"recordType").toUpperCase(Locale.ROOT),required(body,"title"),body.get("grade"),body.get("score"),body.get("maximumScore"),body.get("comments"),optionalDate(body,"achievedOn"),user(actor));
        return jdbc.queryForMap("SELECT * FROM manacommunity.education_academic_records WHERE id=? AND community_id=?",id,cid);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> academicHistory(UserPrincipal actor,long institutionId,long studentId) {
        long cid=community(actor);student(institutionId,studentId,cid);if(!isStaff(actor,institutionId)&&!isGuardian(actor,studentId,cid))throw forbidden("You cannot access this academic history");
        return jdbc.queryForList("SELECT r.*,y.name AS academic_year,c.name AS course_name FROM manacommunity.education_academic_records r JOIN manacommunity.education_academic_years y ON y.id=r.academic_year_id AND y.community_id=r.community_id LEFT JOIN manacommunity.education_courses c ON c.id=r.course_id AND c.community_id=r.community_id WHERE r.institution_id=? AND r.community_id=? AND r.student_id=? ORDER BY y.starts_on DESC,r.achieved_on DESC,r.id DESC",institutionId,cid,studentId);
    }

    @Transactional
    public Map<String,Object> sendParentMessage(UserPrincipal actor,long institutionId,long studentId,Map<String,Object> body) {
        long cid=community(actor);if(!canManageStudent(actor,institutionId,studentId,cid))throw forbidden("Parent communication requires an administrator or assigned teacher");student(institutionId,studentId,cid);
        List<Long> guardianIds=jdbc.query("SELECT guardian_user_id FROM manacommunity.education_student_guardians WHERE institution_id=? AND community_id=? AND student_id=? AND status='ACTIVE' AND portal_access=true",(rs,n)->rs.getLong(1),institutionId,cid,studentId);
        if(guardianIds.isEmpty())throw bad("This student has no active guardian with portal access");String subject=required(body,"subject"),text=required(body,"body");String type=body.getOrDefault("messageType","GENERAL").toString().toUpperCase(Locale.ROOT);
        Long lastId=null;for(Long guardian:guardianIds)lastId=jdbc.queryForObject("INSERT INTO manacommunity.education_parent_messages(institution_id,community_id,student_id,recipient_user_id,sender_user_id,subject,body,message_type) VALUES (?,?,?,?,?,?,?,?) RETURNING id",Long.class,institutionId,cid,studentId,guardian,user(actor),subject,text,type);
        dashboard.notifyParents(institutionId,cid,studentId,"PARENT_MESSAGE",subject,text,"PARENT_MESSAGE",lastId);
        return Map.of("sent",true,"recipientCount",guardianIds.size(),"lastMessageId",lastId);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> parentInbox(UserPrincipal actor) {
        return jdbc.queryForList("SELECT * FROM manacommunity.education_parent_inbox(?)", user(actor));
    }

    @Transactional
    public Map<String,Object> sendParentReply(UserPrincipal actor,Map<String,Object> body) {
        long uid=user(actor),studentId=number(body,"studentId"),staffId=number(body,"staffUserId");
        String subject=required(body,"subject"),text=required(body,"body");
        if(actor.getCommunityId()==null){
            try {
                return jdbc.queryForMap(
                        "SELECT * FROM manacommunity.education_parent_send_reply(?,?,?,?,?)",
                        uid,studentId,staffId,subject,text);
            } catch(org.springframework.dao.DataAccessException ex) {
                String msg=ex.getMostSpecificCause()!=null?ex.getMostSpecificCause().getMessage():ex.getMessage();
                if(msg!=null && msg.contains("active guardian relationship")) throw forbidden("An active guardian relationship is required to contact the school");
                throw bad("staffUserId must be an active school administrator or teacher");
            }
        }
        long cid=community(actor);
        if(!isGuardian(actor,studentId,cid))throw forbidden("An active guardian relationship is required to contact the school");
        Map<String,Object>s=jdbc.queryForMap("SELECT institution_id FROM manacommunity.education_students WHERE id=? AND community_id=?",studentId,cid);long institutionId=((Number)s.get("institution_id")).longValue();
        Integer staff=jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_institution_members WHERE institution_id=? AND community_id=? AND user_id=? AND status='ACTIVE' AND role IN ('OWNER','ADMIN','PRINCIPAL','TEACHER')",Integer.class,institutionId,cid,staffId);if(staff==null||staff==0)throw bad("staffUserId must be an active school administrator or teacher");
        Long id=jdbc.queryForObject("INSERT INTO manacommunity.education_parent_messages(institution_id,community_id,student_id,recipient_user_id,sender_user_id,subject,body,message_type) VALUES (?,?,?,?,?,?,?,'PARENT_REPLY') RETURNING id",Long.class,institutionId,cid,studentId,staffId,uid,subject,text);
        return jdbc.queryForMap("SELECT id,student_id,recipient_user_id,sender_user_id,subject,message_type,sent_at FROM manacommunity.education_parent_messages WHERE id=? AND community_id=?",id,cid);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> staffInbox(UserPrincipal actor,long institutionId) {
        long cid=community(actor);if(!isStaff(actor,institutionId))throw forbidden("Active institution membership is required");
        return jdbc.queryForList("SELECT m.id,m.student_id,m.sender_user_id,m.subject,m.body,m.message_type,m.sent_at,m.read_at,s.given_name,s.family_name FROM manacommunity.education_parent_messages m JOIN manacommunity.education_student_guardians g ON g.student_id=m.student_id AND g.community_id=m.community_id AND g.guardian_user_id=m.sender_user_id JOIN manacommunity.education_students s ON s.id=m.student_id AND s.community_id=m.community_id WHERE m.institution_id=? AND m.community_id=? AND m.recipient_user_id=? AND m.message_type='PARENT_REPLY' AND g.status='ACTIVE' ORDER BY m.sent_at DESC",institutionId,cid,user(actor));
    }

    @Transactional
    public Map<String,Object> markMessageRead(UserPrincipal actor,long messageId) {
        long uid=user(actor);
        if(actor.getCommunityId()==null){
            List<Map<String,Object>> rows=jdbc.queryForList(
                    "SELECT * FROM manacommunity.education_parent_mark_message_read(?,?)",uid,messageId);
            if(rows.isEmpty())throw notFound("Parent message not found");
            return rows.get(0);
        }
        long cid=community(actor);int count=jdbc.update("UPDATE manacommunity.education_parent_messages SET read_at=COALESCE(read_at,NOW()) WHERE id=? AND community_id=? AND recipient_user_id=?",messageId,cid,uid);if(count==0)throw notFound("Parent message not found");return jdbc.queryForMap("SELECT id,read_at FROM manacommunity.education_parent_messages WHERE id=? AND community_id=?",messageId,cid);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> transferHistory(UserPrincipal actor,long institutionId,long studentId) {
        long cid=community(actor);student(institutionId,studentId,cid);if(!isStaff(actor,institutionId)&&!isGuardian(actor,studentId,cid))throw forbidden("You cannot access this transfer history");
        return jdbc.queryForList("SELECT t.*,fb.name AS from_branch,tb.name AS to_branch,fs.name AS from_section,ts.name AS to_section,fy.name AS from_academic_year,ty.name AS to_academic_year FROM manacommunity.education_student_transfers t JOIN manacommunity.education_student_enrollments fe ON fe.id=t.from_enrollment_id AND fe.community_id=t.community_id JOIN manacommunity.education_student_enrollments te ON te.id=t.to_enrollment_id AND te.community_id=t.community_id JOIN manacommunity.education_branches fb ON fb.id=fe.branch_id AND fb.community_id=fe.community_id JOIN manacommunity.education_branches tb ON tb.id=te.branch_id AND tb.community_id=te.community_id JOIN manacommunity.education_sections fs ON fs.id=fe.section_id AND fs.community_id=fe.community_id JOIN manacommunity.education_sections ts ON ts.id=te.section_id AND ts.community_id=te.community_id JOIN manacommunity.education_academic_years fy ON fy.id=fe.academic_year_id AND fy.community_id=fe.community_id JOIN manacommunity.education_academic_years ty ON ty.id=te.academic_year_id AND ty.community_id=te.community_id WHERE t.institution_id=? AND t.community_id=? AND t.student_id=? ORDER BY t.transferred_on DESC,t.id DESC",institutionId,cid,studentId);
    }

    @Transactional
    public Map<String,Object> revokeIdCard(UserPrincipal actor,long institutionId,long studentId) {
        long cid=community(actor);requireAdmin(actor,institutionId);student(institutionId,studentId,cid);int changed=jdbc.update("UPDATE manacommunity.education_student_id_cards SET status='REVOKED',revoked_at=NOW() WHERE institution_id=? AND community_id=? AND student_id=? AND status='ACTIVE'",institutionId,cid,studentId);if(changed==0)throw notFound("Active ID card not found");return Map.of("revoked",true);
    }

    @Transactional
    public Map<String,Object> upsertMedical(UserPrincipal actor,long institutionId,long studentId,Map<String,Object> body) {
        long cid=community(actor);requireAdmin(actor,institutionId);student(institutionId,studentId,cid);
        jdbc.update("INSERT INTO manacommunity.education_student_medical_records(institution_id,community_id,student_id,blood_group,allergies,conditions,vaccinations,emergency_notes,doctor_name,updated_by) VALUES (?,?,?,?,?,?,?,?,?,?) ON CONFLICT (institution_id,student_id) DO UPDATE SET blood_group=EXCLUDED.blood_group,allergies=EXCLUDED.allergies,conditions=EXCLUDED.conditions,vaccinations=EXCLUDED.vaccinations,emergency_notes=EXCLUDED.emergency_notes,doctor_name=EXCLUDED.doctor_name,updated_by=EXCLUDED.updated_by,updated_at=NOW()",
                institutionId,cid,studentId,body.get("bloodGroup"),body.get("allergies"),body.get("conditions"),body.get("vaccinations"),body.get("emergencyNotes"),body.get("doctorName"),user(actor));
        return jdbc.queryForMap("SELECT * FROM manacommunity.education_student_medical_records WHERE institution_id=? AND student_id=? AND community_id=?",institutionId,studentId,cid);
    }

    @Transactional(readOnly=true)
    public Map<String,Object> medical(UserPrincipal actor,long institutionId,long studentId) {
        long cid=community(actor);student(institutionId,studentId,cid);
        if(!isStaff(actor,institutionId)&&!isGuardian(actor,studentId,cid))throw forbidden("Medical record access requires staff or guardian authorization");
        List<Map<String,Object>> rows=jdbc.queryForList("SELECT * FROM manacommunity.education_student_medical_records WHERE institution_id=? AND student_id=? AND community_id=?",institutionId,studentId,cid);
        return rows.isEmpty()?Map.of("studentId",studentId):rows.get(0);
    }

    @Transactional
    public Map<String,Object> recordPreschoolLog(UserPrincipal actor,long institutionId,long studentId,Map<String,Object> body) {
        long cid=community(actor);if(!canManageStudent(actor,institutionId,studentId,cid))throw forbidden("Teacher or admin access required");
        Map<String,Object> stu=student(institutionId,studentId,cid);
        Date logDate=optionalDate(body,"logDate")==null?Date.valueOf(LocalDate.now()):optionalDate(body,"logDate");
        Long id=jdbc.queryForObject("INSERT INTO manacommunity.education_preschool_logs(institution_id,community_id,branch_id,student_id,log_date,meal_status,nap_minutes,mood,activities,notes,recorded_by) VALUES (?,?,?,?,?,?,?,?,?,?,?) ON CONFLICT (student_id,log_date) DO UPDATE SET meal_status=EXCLUDED.meal_status,nap_minutes=EXCLUDED.nap_minutes,mood=EXCLUDED.mood,activities=EXCLUDED.activities,notes=EXCLUDED.notes,recorded_by=EXCLUDED.recorded_by RETURNING id",
                Long.class,institutionId,cid,stu.get("branch_id"),studentId,logDate,body.get("mealStatus"),body.get("napMinutes")==null?null:((Number)body.get("napMinutes")).intValue(),body.get("mood"),body.get("activities"),body.get("notes"),user(actor));
        return jdbc.queryForMap("SELECT * FROM manacommunity.education_preschool_logs WHERE id=? AND community_id=?",id,cid);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> preschoolLogs(UserPrincipal actor,long institutionId,long studentId) {
        long cid=community(actor);student(institutionId,studentId,cid);
        if(!isStaff(actor,institutionId)&&!isGuardian(actor,studentId,cid))throw forbidden("Access requires staff or guardian authorization");
        return jdbc.queryForList("SELECT * FROM manacommunity.education_preschool_logs WHERE institution_id=? AND student_id=? AND community_id=? ORDER BY log_date DESC LIMIT 60",institutionId,studentId,cid);
    }

    @Transactional
    public Map<String,Object> issuePickupOtp(UserPrincipal actor,long institutionId,long studentId) {
        long cid=community(actor),uid=user(actor);student(institutionId,studentId,cid);
        Integer auth=jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_student_guardians WHERE institution_id=? AND community_id=? AND student_id=? AND guardian_user_id=? AND status='ACTIVE' AND pickup_authorized=true",Integer.class,institutionId,cid,studentId,uid);
        if(auth==null||auth==0)throw forbidden("Pickup-authorized guardian role required");
        jdbc.update("UPDATE manacommunity.education_pickup_verifications SET status='EXPIRED' WHERE student_id=? AND community_id=? AND status='ACTIVE'",studentId,cid);
        String otp=String.format("%06d",secureRandom.nextInt(1_000_000));
        jdbc.update("INSERT INTO manacommunity.education_pickup_verifications(institution_id,community_id,student_id,guardian_user_id,otp_hash,expires_at) VALUES (?,?,?,?,?,NOW()+INTERVAL '30 minutes')",
                institutionId,cid,studentId,uid,sha256(otp));
        return Map.of("studentId",studentId,"otp",otp,"expiresInMinutes",30);
    }

    @Transactional
    public Map<String,Object> verifyPickupOtp(UserPrincipal actor,long institutionId,long studentId,Map<String,Object> body) {
        long cid=community(actor);if(!isStaff(actor,institutionId))throw forbidden("Staff authorization required to verify pickup");
        String otp=required(body,"otp");
        int n=jdbc.update("UPDATE manacommunity.education_pickup_verifications SET status='VERIFIED',verified_at=NOW(),verified_by=? WHERE institution_id=? AND community_id=? AND student_id=? AND otp_hash=? AND status='ACTIVE' AND expires_at>=NOW()",
                user(actor),institutionId,cid,studentId,sha256(otp));
        if(n==0)throw bad("Invalid or expired pickup OTP");
        return Map.of("verified",true,"studentId",studentId);
    }

    @Transactional
    @SuppressWarnings("unchecked")
    public Map<String,Object> syncAttendanceBatch(UserPrincipal actor,long institutionId,Map<String,Object> body) {
        community(actor);
        Object raw=body.get("records");
        if(!(raw instanceof List<?> list)||list.isEmpty())throw bad("records must contain at least one attendance entry");
        if(list.size()>200)throw bad("At most 200 records can be synced per batch");
        List<Map<String,Object>> synced=new ArrayList<>(), rejected=new ArrayList<>();
        for(Object item:list) {
            if(!(item instanceof Map<?,?> m))continue;
            Map<String,Object> entry=new LinkedHashMap<>((Map<String,Object>)m);
            Object queueId=entry.get("clientQueueId");
            try {
                long sid=number(entry,"studentId");
                Map<String,Object> saved=recordAttendance(actor,institutionId,sid,entry);
                Map<String,Object> ok=new LinkedHashMap<>(saved);
                if(queueId!=null)ok.put("clientQueueId",queueId);
                synced.add(ok);
            } catch(Exception ex) {
                Map<String,Object> err=new LinkedHashMap<>();
                err.put("studentId",entry.get("studentId"));
                if(queueId!=null)err.put("clientQueueId",queueId);
                err.put("error",ex.getMessage());
                rejected.add(err);
            }
        }
        return Map.of("syncedCount",synced.size(),"rejectedCount",rejected.size(),"synced",synced,"rejected",rejected);
    }

    @Transactional
    public Map<String,Object> upsertSafetyControls(UserPrincipal actor,long institutionId,long studentId,Map<String,Object> body) {
        long cid=community(actor);student(institutionId,studentId,cid);
        if(!isStaff(actor,institutionId)&&!isGuardian(actor,studentId,cid))throw forbidden("Admin or active guardian access required");
        boolean dir=Boolean.TRUE.equals(body.get("directoryVisible"));
        boolean photo=Boolean.TRUE.equals(body.get("photoReleaseConsent"));
        boolean tracking=body.get("liveTransportTrackingShared")==null||Boolean.TRUE.equals(body.get("liveTransportTrackingShared"));
        boolean pickupOtp=body.get("requirePickupOtp")==null||Boolean.TRUE.equals(body.get("requirePickupOtp"));
        boolean medicalShare=body.get("emergencyMedicalShare")==null||Boolean.TRUE.equals(body.get("emergencyMedicalShare"));
        jdbc.update("""
                INSERT INTO manacommunity.education_student_safety_controls(institution_id,community_id,student_id,directory_visible,photo_release_consent,live_transport_tracking_shared,require_pickup_otp,emergency_medical_share,updated_by)
                VALUES (?,?,?,?,?,?,?,?,?)
                ON CONFLICT (institution_id,student_id) DO UPDATE SET directory_visible=EXCLUDED.directory_visible,photo_release_consent=EXCLUDED.photo_release_consent,
                  live_transport_tracking_shared=EXCLUDED.live_transport_tracking_shared,require_pickup_otp=EXCLUDED.require_pickup_otp,emergency_medical_share=EXCLUDED.emergency_medical_share,
                  updated_by=EXCLUDED.updated_by,updated_at=NOW()
                """,institutionId,cid,studentId,dir,photo,tracking,pickupOtp,medicalShare,user(actor));
        return safetyControls(actor,institutionId,studentId);
    }

    @Transactional(readOnly=true)
    public Map<String,Object> safetyControls(UserPrincipal actor,long institutionId,long studentId) {
        long cid=community(actor);student(institutionId,studentId,cid);
        if(!isStaff(actor,institutionId)&&!isGuardian(actor,studentId,cid))throw forbidden("Admin or active guardian access required");
        List<Map<String,Object>> rows=jdbc.queryForList("SELECT * FROM manacommunity.education_student_safety_controls WHERE institution_id=? AND student_id=? AND community_id=?",institutionId,studentId,cid);
        return rows.isEmpty()?Map.of("studentId",studentId,"directory_visible",false,"photo_release_consent",false,"live_transport_tracking_shared",true,"require_pickup_otp",true,"emergency_medical_share",true):rows.get(0);
    }

    @Transactional
    public Map<String,Object> addPickupDelegate(UserPrincipal actor,long institutionId,long studentId,Map<String,Object> body) {
        long cid=community(actor);student(institutionId,studentId,cid);
        if(!isStaff(actor,institutionId)&&!isGuardian(actor,studentId,cid))throw forbidden("Admin or active guardian access required");
        Long id=jdbc.queryForObject("INSERT INTO manacommunity.education_pickup_delegates(institution_id,community_id,student_id,authorized_by_user_id,delegate_name,phone,relationship,expires_on) VALUES (?,?,?,?,?,?,?,?) RETURNING id",
                Long.class,institutionId,cid,studentId,user(actor),required(body,"delegateName"),required(body,"phone"),required(body,"relationship"),optionalDate(body,"expiresOn"));
        return jdbc.queryForMap("SELECT * FROM manacommunity.education_pickup_delegates WHERE id=? AND community_id=?",id,cid);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> pickupDelegates(UserPrincipal actor,long institutionId,long studentId) {
        long cid=community(actor);student(institutionId,studentId,cid);
        if(!isStaff(actor,institutionId)&&!isGuardian(actor,studentId,cid))throw forbidden("Admin or active guardian access required");
        return jdbc.queryForList("SELECT * FROM manacommunity.education_pickup_delegates WHERE institution_id=? AND student_id=? AND community_id=? AND active=TRUE ORDER BY id DESC",institutionId,studentId,cid);
    }

    @Transactional
    public Map<String,Object> revokePickupDelegate(UserPrincipal actor,long institutionId,long studentId,long delegateId) {
        long cid=community(actor);student(institutionId,studentId,cid);
        if(!isStaff(actor,institutionId)&&!isGuardian(actor,studentId,cid))throw forbidden("Admin or active guardian access required");
        int n=jdbc.update("UPDATE manacommunity.education_pickup_delegates SET active=FALSE WHERE id=? AND institution_id=? AND student_id=? AND community_id=? AND active=TRUE",delegateId,institutionId,studentId,cid);
        if(n==0)throw notFound("Active pickup delegate not found");
        return Map.of("revoked",true,"id",delegateId);
    }

    /** Digital Diary: daily class/student notes with optional S3 attachment & parent acknowledgment (V631). */
    @Transactional
    public Map<String,Object> createDiaryEntry(UserPrincipal actor,long institutionId,Map<String,Object> body) {
        long cid=community(actor);
        if(!isStaff(actor,institutionId))throw forbidden("Active teaching/staff membership required to post diary entries");
        long branchId=number(body,"branchId"), sectionId=number(body,"sectionId");
        Long studentId=body.get("studentId")==null?null:number(body,"studentId");
        if(studentId!=null) student(institutionId,studentId,cid);
        String entryType=body.get("entryType")==null?"CLASSWORK":body.get("entryType").toString().trim().toUpperCase(Locale.ROOT);
        if(!Set.of("CLASSWORK","HOMEWORK_NOTE","BEHAVIOUR","REMARK","CIRCULAR").contains(entryType))throw bad("Invalid diary entryType");
        Date diaryDate=optionalDate(body,"diaryDate")==null?Date.valueOf(LocalDate.now()):optionalDate(body,"diaryDate");
        UUID mediaId=body.get("mediaId")==null||body.get("mediaId").toString().isBlank()?null:parseUuid(body.get("mediaId"),"mediaId");
        String title=required(body,"title"), notes=required(body,"notes");
        Long id=jdbc.queryForObject("""
                INSERT INTO manacommunity.education_digital_diary_entries
                    (institution_id,community_id,branch_id,section_id,student_id,diary_date,entry_type,title,notes,media_id,created_by)
                VALUES (?,?,?,?,?,?,?,?,?,?,?) RETURNING id
                """,Long.class,institutionId,cid,branchId,sectionId,studentId,diaryDate,entryType,title,notes,mediaId,user(actor));
        if(studentId!=null) {
            dashboard.notifyParents(institutionId,cid,studentId,"DIGITAL_DIARY","Diary note: "+title,notes,"DIARY_ENTRY",id);
        }
        return jdbc.queryForMap("SELECT * FROM manacommunity.education_digital_diary_entries WHERE id=? AND community_id=?",id,cid);
    }

    @Transactional(readOnly=true)
    public List<Map<String,Object>> diaryEntries(UserPrincipal actor,long institutionId,Long sectionId,Long studentId) {
        long cid=community(actor);long uid=user(actor);
        boolean staff=isStaff(actor,institutionId);
        if(!staff && (studentId==null || !isGuardian(actor,studentId,cid))) {
            throw forbidden("Staff membership or active guardian access required for digital diary");
        }
        StringBuilder sql=new StringBuilder("""
                SELECT d.*,u.full_name AS author_name,sec.name AS section_name,
                       (SELECT COUNT(*) FROM manacommunity.education_digital_diary_acks a WHERE a.diary_entry_id=d.id) AS ack_count,
                       EXISTS(SELECT 1 FROM manacommunity.education_digital_diary_acks a WHERE a.diary_entry_id=d.id AND a.guardian_user_id=?) AS acknowledged_by_me
                FROM manacommunity.education_digital_diary_entries d
                LEFT JOIN manacommunity.app_user u ON u.id=d.created_by
                LEFT JOIN manacommunity.education_sections sec ON sec.id=d.section_id
                WHERE d.institution_id=? AND d.community_id=?
                """);
        List<Object> params=new ArrayList<>(List.of(uid,institutionId,cid));
        if(sectionId!=null){sql.append(" AND d.section_id=?");params.add(sectionId);}
        if(studentId!=null){sql.append(" AND (d.student_id IS NULL OR d.student_id=?)");params.add(studentId);}
        sql.append(" ORDER BY d.diary_date DESC,d.id DESC LIMIT 100");
        return jdbc.queryForList(sql.toString(),params.toArray());
    }

    @Transactional
    public Map<String,Object> acknowledgeDiaryEntry(UserPrincipal actor,long institutionId,long entryId,Map<String,Object> body) {
        long cid=community(actor);long uid=user(actor);
        long studentId=number(body,"studentId");
        student(institutionId,studentId,cid);
        if(!isGuardian(actor,studentId,cid)&&!isStaff(actor,institutionId))throw forbidden("Active guardian access required to acknowledge diary");
        Long id=jdbc.queryForObject("""
                INSERT INTO manacommunity.education_digital_diary_acks(institution_id,community_id,diary_entry_id,student_id,guardian_user_id,note)
                VALUES (?,?,?,?,?,?)
                ON CONFLICT (diary_entry_id,student_id,guardian_user_id) DO UPDATE SET note=COALESCE(EXCLUDED.note,manacommunity.education_digital_diary_acks.note),acknowledged_at=NOW()
                RETURNING id
                """,Long.class,institutionId,cid,entryId,studentId,uid,body.get("note"));
        return jdbc.queryForMap("SELECT * FROM manacommunity.education_digital_diary_acks WHERE id=? AND community_id=?",id,cid);
    }

    @Transactional(readOnly=true)
    public Map<String,Object> studentLifecycle(UserPrincipal actor,long institutionId,long studentId) {
        long cid=community(actor);
        Map<String,Object> stu=student(institutionId,studentId,cid);
        if(!isStaff(actor,institutionId)&&!isGuardian(actor,studentId,cid))throw forbidden("You cannot access this student's lifecycle");

        List<Map<String,Object>> enrollments=jdbc.queryForList("""
                SELECT e.*,b.name AS branch_name,sec.name AS section_name,y.name AS academic_year_name
                FROM manacommunity.education_student_enrollments e
                LEFT JOIN manacommunity.education_branches b ON b.id=e.branch_id
                LEFT JOIN manacommunity.education_sections sec ON sec.id=e.section_id
                LEFT JOIN manacommunity.education_academic_years y ON y.id=e.academic_year_id
                WHERE e.institution_id=? AND e.community_id=? AND e.student_id=? ORDER BY e.enrolled_on ASC,e.id ASC
                """,institutionId,cid,studentId);
        List<Map<String,Object>> promotions=jdbc.queryForList("""
                SELECT p.*,fy.name AS from_year_name,ty.name AS to_year_name
                FROM manacommunity.education_student_promotions p
                LEFT JOIN manacommunity.education_academic_years fy ON fy.id=p.from_academic_year_id
                LEFT JOIN manacommunity.education_academic_years ty ON ty.id=p.to_academic_year_id
                WHERE p.institution_id=? AND p.community_id=? AND p.student_id=? ORDER BY p.promoted_at ASC
                """,institutionId,cid,studentId);
        List<Map<String,Object>> transfers=jdbc.queryForList("SELECT * FROM manacommunity.education_student_transfers WHERE institution_id=? AND community_id=? AND student_id=? ORDER BY transferred_on ASC",institutionId,cid,studentId);
        List<Map<String,Object>> reportCards=jdbc.queryForList("SELECT id,academic_year_id,term_name,overall_grade,percentage,status,published_at,created_at FROM manacommunity.education_report_cards WHERE institution_id=? AND community_id=? AND student_id=? ORDER BY created_at ASC",institutionId,cid,studentId);
        List<Map<String,Object>> certificates=jdbc.queryForList("SELECT id,certificate_type,certificate_number,title,status,issued_at FROM manacommunity.education_certificates WHERE institution_id=? AND community_id=? AND student_id=? ORDER BY issued_at ASC",institutionId,cid,studentId);
        List<Map<String,Object>> alumni=jdbc.queryForList("SELECT * FROM manacommunity.education_alumni_profiles WHERE institution_id=? AND community_id=? AND student_id=?",institutionId,cid,studentId);

        List<Map<String,Object>> stages=new ArrayList<>();
        stages.add(Map.of("stage","ADMISSION","date",String.valueOf(stu.get("admission_date")),"detail","Student "+stu.get("student_code")+" registered ("+stu.get("status")+")"));
        for(Map<String,Object> e:enrollments) stages.add(Map.of("stage","ENROLLMENT","date",String.valueOf(e.get("enrolled_on")),"detail",e.get("academic_year_name")+" · "+e.get("section_name")+" ("+e.get("status")+")"));
        for(Map<String,Object> rc:reportCards) stages.add(Map.of("stage","ACADEMIC_PROGRESS","date",String.valueOf(rc.get("created_at")),"detail","Report Card "+rc.get("term_name")+": "+rc.get("percentage")+"% ("+rc.get("overall_grade")+")"));
        for(Map<String,Object> p:promotions) stages.add(Map.of("stage",String.valueOf(p.get("action")),"date",String.valueOf(p.get("promoted_at")),"detail",Objects.toString(p.get("from_year_name"),"")+" -> "+Objects.toString(p.get("to_year_name"),"Graduated")));
        for(Map<String,Object> tr:transfers) stages.add(Map.of("stage","TRANSFER","date",String.valueOf(tr.get("transferred_on")),"detail",Objects.toString(tr.get("reason"),"Section/Branch transfer")));
        for(Map<String,Object> c:certificates) stages.add(Map.of("stage","GRADUATION_CREDENTIAL","date",String.valueOf(c.get("issued_at")),"detail",c.get("certificate_type")+" #"+c.get("certificate_number")));
        for(Map<String,Object> al:alumni) stages.add(Map.of("stage","ALUMNI","date",String.valueOf(al.get("created_at")),"detail","Alumni Class of "+al.get("graduation_year")+" ("+al.get("status")+")"));

        Map<String,Object> out=new LinkedHashMap<>();
        out.put("student",stu);
        out.put("enrollments",enrollments);
        out.put("promotions",promotions);
        out.put("transfers",transfers);
        out.put("reportCards",reportCards);
        out.put("certificates",certificates);
        out.put("alumniProfile",alumni.isEmpty()?null:alumni.get(0));
        out.put("stages",stages);
        return out;
    }

    private String normalizeVaultDocType(String raw) {
        String up=raw.trim().toUpperCase(Locale.ROOT);
        return VAULT_DOCUMENT_TYPES.contains(up)?up:"OTHER";
    }
    private void logDocumentAudit(long inst,long cid,long docId,long stuId,long actorId,String action,String note) {
        jdbc.update("INSERT INTO manacommunity.education_student_document_audit(institution_id,community_id,document_id,student_id,actor_user_id,action,note) VALUES (?,?,?,?,?,?,?)",inst,cid,docId,stuId,actorId,action,note);
    }

    private Map<String,Object> student(long institutionId,long studentId,long cid){try{return jdbc.queryForMap("SELECT * FROM manacommunity.education_students WHERE id=? AND institution_id=? AND community_id=?",studentId,institutionId,cid);}catch(org.springframework.dao.EmptyResultDataAccessException e){throw notFound("Student not found");}}
    private boolean isGuardian(UserPrincipal p,long studentId,long cid){Integer n=jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_student_guardians WHERE student_id=? AND community_id=? AND guardian_user_id=? AND status='ACTIVE' AND portal_access=true",Integer.class,studentId,cid,user(p));return n!=null&&n>0;}
    private boolean isStaff(UserPrincipal p,long institutionId){if(superAdmin(p))return true;Integer n=jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_institution_members WHERE institution_id=? AND community_id=? AND user_id=? AND status='ACTIVE' AND role IN ('OWNER','ADMIN','PRINCIPAL','TEACHER','FINANCE_OFFICER','TRANSPORT_MANAGER','LIBRARIAN','WARDEN','STAFF')",Integer.class,institutionId,community(p),user(p));return n!=null&&n>0;}
    private boolean isAssignedTeacher(UserPrincipal p,long studentId,long cid){Integer n=jdbc.queryForObject("SELECT COUNT(*) FROM manacommunity.education_teacher_allocations a JOIN manacommunity.education_student_enrollments e ON e.section_id=a.section_id AND e.academic_year_id=a.academic_year_id AND e.community_id=a.community_id WHERE e.student_id=? AND e.community_id=? AND e.status='ACTIVE' AND a.teacher_user_id=? AND a.active=true",Integer.class,studentId,cid,user(p));return n!=null&&n>0;}
    private boolean canManageStudent(UserPrincipal p,long institutionId,long studentId,long cid){if(superAdmin(p))return true;String role;try{role=jdbc.queryForObject("SELECT role FROM manacommunity.education_institution_members WHERE institution_id=? AND community_id=? AND user_id=? AND status='ACTIVE'",String.class,institutionId,cid,user(p));}catch(Exception e){return false;}if(Set.of("OWNER","ADMIN","PRINCIPAL").contains(role))return true;return "TEACHER".equals(role)&&isAssignedTeacher(p,studentId,cid);}
    private boolean isPrincipalOrAdmin(UserPrincipal p,long institutionId,long cid){if(superAdmin(p))return true;try{String role=jdbc.queryForObject("SELECT role FROM manacommunity.education_institution_members WHERE institution_id=? AND community_id=? AND user_id=? AND status='ACTIVE'",String.class,institutionId,cid,user(p));return Set.of("OWNER","ADMIN","PRINCIPAL").contains(role);}catch(Exception e){return false;}}
    private void requireAdmin(UserPrincipal p,long institutionId){if(superAdmin(p))return;String role;try{role=jdbc.queryForObject("SELECT role FROM manacommunity.education_institution_members WHERE institution_id=? AND community_id=? AND user_id=? AND status='ACTIVE'",String.class,institutionId,community(p),user(p));}catch(Exception e){throw forbidden("Active institution administrator membership is required");}if(!Set.of("OWNER","ADMIN","PRINCIPAL").contains(role))throw forbidden("Institution administrator role is required");}
    private boolean superAdmin(UserPrincipal p){if(p==null||p.getAuthorities()==null)return false;return p.getAuthorities().stream().anyMatch(a->Set.of("ROLE_SUPER_ADMIN","SUPER_ADMIN").contains(a.getAuthority().toUpperCase(Locale.ROOT)));}
    private long community(UserPrincipal p){if(p==null||p.getCommunityId()==null)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"An active community context is required");return p.getCommunityId();}
    private long user(UserPrincipal p){if(p==null||p.getId()==null)throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Authentication required");return p.getId();}
    private long number(Map<String,Object>b,String k){Object v=b.get(k);if(!(v instanceof Number n))throw bad(k+" is required and must be numeric");return n.longValue();}
    private String required(Map<String,Object>b,String k){Object v=b.get(k);if(v==null||v.toString().isBlank())throw bad(k+" is required");return v.toString().trim();}
    private Date optionalDate(Map<String,Object>b,String k){Object v=b.get(k);if(v==null||v.toString().isBlank())return null;try{return Date.valueOf(LocalDate.parse(v.toString()));}catch(Exception e){throw bad(k+" must be an ISO date");}}
    private UUID parseUuid(Object value,String name){try{return UUID.fromString(value.toString());}catch(Exception e){throw bad(name+" must be a UUID");}}
    private String studentModuleId(long id){return "student-"+id;}
    private String sha256(String value){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException("SHA-256 unavailable",e);}}
    private ResponseStatusException bad(String m){return new ResponseStatusException(HttpStatus.BAD_REQUEST,m);}
    private ResponseStatusException forbidden(String m){return new ResponseStatusException(HttpStatus.FORBIDDEN,m);}
    private ResponseStatusException notFound(String m){return new ResponseStatusException(HttpStatus.NOT_FOUND,m);}
}
