package com.manacommunity.api.platform.openuser;

import com.manacommunity.api.education.service.EducationStudentService;
import com.manacommunity.api.user.security.UserPrincipal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@DisplayName("Education standalone parent/guardian RLS helper tests")
class EducationParentRlsHelpersTest {

    @Test
    @DisplayName("Standalone non-resident parent (communityId=null) reads children, inbox, attendance, and academics via SECURITY DEFINER helpers")
    void standaloneParent_readsViaGuardianHelpersWithoutCommunity() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        EducationStudentService service = mock(EducationStudentService.class, CALLS_REAL_METHODS);
        ReflectionTestUtils.setField(service, "jdbc", jdbc);

        UserPrincipal standaloneParent = new UserPrincipal(505L, "parent@mana.test", "", List.of(), null, null);

        when(jdbc.queryForList(anyString(), eq(505L)))
                .thenReturn(List.of(Map.of("student_id", 12L, "given_name", "Ananya")));
        when(jdbc.queryForList(eq("SELECT * FROM manacommunity.education_parent_child_attendance(?,?)"), eq(505L), eq(12L)))
                .thenReturn(List.of(Map.of("status", "PRESENT")));
        when(jdbc.queryForList(eq("SELECT * FROM manacommunity.education_parent_child_academics(?,?)"), eq(505L), eq(12L)))
                .thenReturn(List.of(Map.of("title", "Unit Test 1", "grade", "A+")));
        when(jdbc.queryForList(eq("SELECT * FROM manacommunity.education_parent_child_fee_invoices(?,?)"), eq(505L), eq(12L)))
                .thenReturn(List.of(Map.of("status", "PAID", "net_amount", 25000)));
        when(jdbc.queryForList(eq("SELECT * FROM manacommunity.education_parent_child_fee_payments(?,?)"), eq(505L), eq(12L)))
                .thenReturn(List.of(Map.of("method", "UPI", "amount", 25000)));

        assertEquals(1, service.children(standaloneParent).size());
        assertEquals(1, service.parentInbox(standaloneParent).size());
        assertEquals("PRESENT", service.childAttendance(standaloneParent, 12L).get(0).get("status"));
        assertEquals("A+", service.childAcademics(standaloneParent, 12L).get(0).get("grade"));
        Map<String, Object> fees = service.childFees(standaloneParent, 12L);
        assertEquals(1, ((List<?>) fees.get("invoices")).size());
        assertEquals(1, ((List<?>) fees.get("payments")).size());

        verify(jdbc).queryForList("SELECT * FROM manacommunity.education_parent_children_directory(?)", 505L);
        verify(jdbc).queryForList("SELECT * FROM manacommunity.education_parent_inbox(?)", 505L);
        verify(jdbc).queryForList("SELECT * FROM manacommunity.education_parent_child_attendance(?,?)", 505L, 12L);
        verify(jdbc).queryForList("SELECT * FROM manacommunity.education_parent_child_academics(?,?)", 505L, 12L);
        verify(jdbc).queryForList("SELECT * FROM manacommunity.education_parent_child_fee_invoices(?,?)", 505L, 12L);
        verify(jdbc).queryForList("SELECT * FROM manacommunity.education_parent_child_fee_payments(?,?)", 505L, 12L);
    }

    @Test
    @DisplayName("Unauthenticated actor is rejected with 401 before calling RLS helpers")
    void unauthenticatedActor_rejected() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        EducationStudentService service = mock(EducationStudentService.class, CALLS_REAL_METHODS);
        ReflectionTestUtils.setField(service, "jdbc", jdbc);

        assertThrows(ResponseStatusException.class, () -> service.parentInbox(null));
        assertThrows(ResponseStatusException.class, () -> service.childAttendance(null, 12L));
        assertThrows(ResponseStatusException.class, () -> service.childAcademics(null, 12L));
        assertThrows(ResponseStatusException.class, () -> service.childFees(null, 12L));
        assertThrows(ResponseStatusException.class, () -> service.sendParentReply(null, Map.of("studentId", 12L, "staffUserId", 7L, "subject", "Hi", "body", "Hello")));
        assertThrows(ResponseStatusException.class, () -> service.markMessageRead(null, 99L));
        verifyNoInteractions(jdbc);
    }

    @Test
    @DisplayName("Standalone non-resident parent sends reply and marks message read via SECURITY DEFINER helpers")
    void standaloneParent_repliesAndMarksReadWithoutCommunity() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        EducationStudentService service = mock(EducationStudentService.class, CALLS_REAL_METHODS);
        ReflectionTestUtils.setField(service, "jdbc", jdbc);

        UserPrincipal standaloneParent = new UserPrincipal(505L, "parent@mana.test", "", List.of(), null, null);

        when(jdbc.queryForMap(
                "SELECT * FROM manacommunity.education_parent_send_reply(?,?,?,?,?)",
                505L, 12L, 7L, "PTM Question", "Can we reschedule?"))
                .thenReturn(Map.of("id", 701L, "message_type", "PARENT_REPLY"));
        when(jdbc.queryForList(
                "SELECT * FROM manacommunity.education_parent_mark_message_read(?,?)",
                505L, 701L))
                .thenReturn(List.of(Map.of("id", 701L, "read_at", "2026-12-28T10:00:00Z")));

        Map<String, Object> sent = service.sendParentReply(standaloneParent, Map.of(
                "studentId", 12L, "staffUserId", 7L,
                "subject", "PTM Question", "body", "Can we reschedule?"));
        assertEquals(701L, sent.get("id"));
        assertEquals("PARENT_REPLY", sent.get("message_type"));

        Map<String, Object> read = service.markMessageRead(standaloneParent, 701L);
        assertEquals(701L, read.get("id"));

        when(jdbc.queryForList("SELECT * FROM manacommunity.education_parent_mark_message_read(?,?)", 505L, 999L))
                .thenReturn(List.of());
        assertThrows(ResponseStatusException.class, () -> service.markMessageRead(standaloneParent, 999L));
    }
}
