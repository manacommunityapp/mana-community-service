package com.manacommunity.api.education.service;

import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;

/** Context-grounded study assistant using Mana's configured AI provider when enabled. */
@Service @RequiredArgsConstructor
public class EducationBuddyService {
    private final JdbcTemplate jdbc;
    private final ObjectProvider<ChatClient> chatClients;

    @Transactional(readOnly=true)
    public Map<String,Object> ask(UserPrincipal actor,long institution,long student,Map<String,Object>body){if(actor==null||actor.getId()==null||actor.getCommunityId()==null)throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Authentication required");String question=body.get("question")==null?"":body.get("question").toString().trim();if(question.isBlank()||question.length()>4000)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"question is required and must be at most 4000 characters");long community=actor.getCommunityId();Integer access=jdbc.queryForObject("SELECT (SELECT COUNT(*) FROM manacommunity.education_student_accounts WHERE institution_id=? AND community_id=? AND student_id=? AND user_id=?)+(SELECT COUNT(*) FROM manacommunity.education_student_guardians WHERE institution_id=? AND community_id=? AND student_id=? AND guardian_user_id=? AND status='ACTIVE' AND portal_access=TRUE)",Integer.class,institution,community,student,actor.getId(),institution,community,student,actor.getId());if(access==null||access==0)throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Student or active guardian access is required");Map<String,Object>profile=one("SELECT s.given_name,s.family_name,s.status,e.section_id,e.academic_year_id FROM manacommunity.education_students s LEFT JOIN manacommunity.education_student_enrollments e ON e.student_id=s.id AND e.institution_id=s.institution_id AND e.community_id=s.community_id AND e.status='ACTIVE' WHERE s.id=? AND s.institution_id=? AND s.community_id=?",student,institution,community);List<Map<String,Object>>tasks=jdbc.queryForList("SELECT task_type,title,instructions,due_at,course_id FROM manacommunity.education_learning_tasks WHERE institution_id=? AND community_id=? AND section_id=? AND status='PUBLISHED' AND (due_at IS NULL OR due_at>=NOW()) ORDER BY due_at NULLS LAST LIMIT 15",institution,community,profile.get("section_id"));List<Map<String,Object>>exams=jdbc.queryForList("SELECT title,exam_date,starts_at,course_id,instructions FROM manacommunity.education_examinations WHERE institution_id=? AND community_id=? AND section_id=? AND status='SCHEDULED' AND exam_date>=CURRENT_DATE ORDER BY exam_date LIMIT 10",institution,community,profile.get("section_id"));ChatClient client=chatClients.getIfAvailable();if(client==null)throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Mana Buddy is unavailable because the AI provider is not configured");String context="Student: "+profile.get("given_name")+" "+Objects.toString(profile.get("family_name"),"")+"\nUpcoming assignments: "+tasks+"\nUpcoming examinations: "+exams;String answer;try{answer=client.prompt().system(s->s.text("You are Mana Buddy, a supportive education tutor. Use only the supplied academic context for claims about this student's school schedule or coursework. You may explain general academic concepts. Never claim to change grades, attendance, fees, or school records. Do not request passwords or sensitive personal data. If context lacks the answer, say so and suggest asking the teacher. Keep answers age-appropriate, clear and encouraging.\nStudent academic context:\n"+context)).user(question).call().content();}catch(Exception e){throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Mana Buddy could not answer right now",e);}return Map.of("studentId",student,"answer",answer==null?"I couldn't produce an answer just now. Please try again.":answer,"upcomingTaskCount",tasks.size(),"upcomingExamCount",exams.size());}
    private Map<String,Object>one(String q,Object...p){try{return jdbc.queryForMap(q,p);}catch(org.springframework.dao.EmptyResultDataAccessException e){throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Student not found");}}
}
