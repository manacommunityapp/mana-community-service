package com.manacommunity.api.education.service;

import com.manacommunity.api.notification.orchestrator.NotificationDtos.UnifiedNotificationRequest;
import com.manacommunity.api.notification.orchestrator.UnifiedNotificationService;
import com.manacommunity.api.notification.orchestrator.NotificationEnums.NotificationCategory;
import com.manacommunity.api.notification.orchestrator.NotificationEnums.NotificationPriority;
import com.manacommunity.api.notification.orchestrator.NotificationEnums.DeliveryStrategy;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class EducationDashboardService {
    private final JdbcTemplate jdbc;
    private final UnifiedNotificationService notifications;

    @Transactional(readOnly=true)
    public Map<String,Object> parentDashboard(UserPrincipal actor){long user=user(actor),community=community(actor);List<Map<String,Object>> children=jdbc.queryForList("""
        SELECT s.id AS student_id,s.admission_number,s.given_name,s.family_name,s.status AS student_status,
          i.id AS institution_id,i.name AS institution_name,e.section_id,sec.name AS section_name,e.academic_year_id,
          (SELECT ar.attendance_date FROM manacommunity.education_attendance_records ar WHERE ar.student_id=s.id AND ar.community_id=s.community_id ORDER BY ar.attendance_date DESC LIMIT 1) AS last_attendance_date,
          (SELECT ar.status FROM manacommunity.education_attendance_records ar WHERE ar.student_id=s.id AND ar.community_id=s.community_id ORDER BY ar.attendance_date DESC LIMIT 1) AS last_attendance_status,
          (SELECT COUNT(*) FROM manacommunity.education_learning_tasks t WHERE t.section_id=e.section_id AND t.institution_id=s.institution_id AND t.community_id=s.community_id AND t.status='PUBLISHED' AND t.due_at>=NOW()) AS open_learning_tasks,
          (SELECT COALESCE(SUM(fi.net_amount-fi.paid_amount),0) FROM manacommunity.education_fee_invoices fi WHERE fi.student_id=s.id AND fi.community_id=s.community_id AND fi.status IN ('ISSUED','PARTIAL')) AS outstanding_fees
        FROM manacommunity.education_student_guardians g
        JOIN manacommunity.education_students s ON s.id=g.student_id AND s.institution_id=g.institution_id AND s.community_id=g.community_id
        JOIN manacommunity.education_institutions i ON i.id=s.institution_id AND i.community_id=s.community_id
        LEFT JOIN manacommunity.education_student_enrollments e ON e.student_id=s.id AND e.institution_id=s.institution_id AND e.community_id=s.community_id AND e.status='ACTIVE'
        LEFT JOIN manacommunity.education_sections sec ON sec.id=e.section_id AND sec.community_id=e.community_id
        WHERE g.guardian_user_id=? AND g.community_id=? AND g.status='ACTIVE' AND g.portal_access=TRUE
        ORDER BY i.name,s.family_name,s.given_name
        """,user,community);List<Map<String,Object>> unread=jdbc.queryForList("SELECT id,institution_id,notification_type,title,body,reference_type,reference_id,created_at FROM manacommunity.education_notifications WHERE recipient_user_id=? AND read_at IS NULL ORDER BY created_at DESC LIMIT 20",user);return Map.of("children",children,"unreadNotifications",unread,"unreadCount",unread.size());}

    @Transactional(readOnly=true)
    public Map<String,Object> studentDashboard(UserPrincipal actor){long user=user(actor),community=community(actor);List<Map<String,Object>> students=jdbc.queryForList("""
        SELECT s.id AS student_id,s.admission_number,s.given_name,s.family_name,s.status AS student_status,
          i.id AS institution_id,i.name AS institution_name,e.section_id,sec.name AS section_name,e.academic_year_id,
          (SELECT COUNT(*) FROM manacommunity.education_learning_tasks t WHERE t.section_id=e.section_id AND t.institution_id=s.institution_id AND t.community_id=s.community_id AND t.status='PUBLISHED' AND t.due_at>=NOW()) AS open_learning_tasks,
          (SELECT COALESCE(SUM(fi.net_amount-fi.paid_amount),0) FROM manacommunity.education_fee_invoices fi WHERE fi.student_id=s.id AND fi.community_id=s.community_id AND fi.status IN ('ISSUED','PARTIAL')) AS outstanding_fees
        FROM manacommunity.education_student_accounts sa
        JOIN manacommunity.education_students s ON s.id=sa.student_id AND s.institution_id=sa.institution_id AND s.community_id=sa.community_id
        JOIN manacommunity.education_institutions i ON i.id=s.institution_id AND i.community_id=s.community_id
        LEFT JOIN manacommunity.education_student_enrollments e ON e.student_id=s.id AND e.institution_id=s.institution_id AND e.community_id=s.community_id AND e.status='ACTIVE'
        LEFT JOIN manacommunity.education_sections sec ON sec.id=e.section_id AND sec.community_id=e.community_id
        WHERE sa.user_id=? AND sa.community_id=? ORDER BY i.name
        """,user,community);List<Map<String,Object>> inbox=jdbc.queryForList("SELECT id,institution_id,notification_type,title,body,reference_type,reference_id,created_at FROM manacommunity.education_notifications WHERE recipient_user_id=? AND read_at IS NULL ORDER BY created_at DESC LIMIT 20",user);return Map.of("students",students,"unreadNotifications",inbox,"unreadCount",inbox.size());}

    @Transactional(readOnly=true)
    public List<Map<String,Object>> inbox(UserPrincipal actor,int limit){long user=user(actor);int safe=Math.max(1,Math.min(100,limit));return jdbc.queryForList("SELECT id,institution_id,notification_type,title,body,reference_type,reference_id,read_at,created_at FROM manacommunity.education_notifications WHERE recipient_user_id=? ORDER BY created_at DESC LIMIT ?",user,safe);}
    @Transactional public Map<String,Object> markRead(UserPrincipal actor,long id){long user=user(actor);int n=jdbc.update("UPDATE manacommunity.education_notifications SET read_at=COALESCE(read_at,NOW()) WHERE id=? AND recipient_user_id=?",id,user);if(n==0)throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Education notification not found");return jdbc.queryForMap("SELECT * FROM manacommunity.education_notifications WHERE id=? AND recipient_user_id=?",id,user);}

    @Transactional
    public int notifyParents(long institution,long community,long student,String type,String title,String body,String refType,Long refId){List<Long>recipients=jdbc.queryForList("SELECT DISTINCT guardian_user_id FROM manacommunity.education_student_guardians WHERE institution_id=? AND community_id=? AND student_id=? AND status='ACTIVE' AND portal_access=TRUE",Long.class,institution,community,student);for(Long recipient:recipients){Long id=jdbc.queryForObject("INSERT INTO manacommunity.education_notifications(institution_id,community_id,recipient_user_id,notification_type,title,body,reference_type,reference_id) VALUES (?,?,?,?,?,?,?,?) RETURNING id",Long.class,institution,community,recipient,type,title,body,refType,refId);try{notifications.orchestrate(UnifiedNotificationRequest.builder().recipientUserId(recipient).category(NotificationCategory.COMMUNITY_NOTICE).priority(NotificationPriority.NORMAL).strategy(DeliveryStrategy.PREFERENCE_BASED).title(title).body(body).data(Map.of("educationNotificationId",id,"institutionId",institution,"studentId",student,"referenceType",refType==null?"":refType,"referenceId",refId==null?0:refId)).actionUrl("/education/parents/dashboard").build());}catch(Exception ex){log.warn("Saved education notification {} but delivery failed",id,ex);}}return recipients.size();}

    private long user(UserPrincipal p){if(p==null||p.getId()==null)throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Authentication required");return p.getId();}
    private long community(UserPrincipal p){if(p==null||p.getCommunityId()==null)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Community context required");return p.getCommunityId();}
}
