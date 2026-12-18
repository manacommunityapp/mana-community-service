package com.manacommunity.api.education;

import com.manacommunity.api.education.security.EducationPermission;
import com.manacommunity.api.education.security.EducationPermissionService;
import com.manacommunity.api.user.security.UserPrincipal;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Within a web request a person's roles, permissions and campus scope are looked up once; outside a request nothing is cached
 * (schedulers, tests), and any access change clears the request's entries.
 */
class EducationPermissionRequestCacheTest {
    private final AtomicInteger queries = new AtomicInteger();
    private EducationPermissionService service;

    @BeforeEach
    void setUp() {
        JdbcTemplate jdbc = org.mockito.Mockito.mock(JdbcTemplate.class, invocation -> {
            String method = invocation.getMethod().getName();
            if (!method.startsWith("query")) return null;
            queries.incrementAndGet();
            String sql = String.valueOf(invocation.getArguments()[0]);
            if ("queryForObject".equals(method)) return sql.contains("class_teacher_user_id") ? Integer.valueOf(0) : Integer.valueOf(1);
            if (sql.contains("SELECT role FROM")) return List.of("TEACHER");
            if (sql.contains("education_role_permissions")) return List.of(Map.of("role_code", "TEACHER", "permission", "PTM_HOST"));
            return List.of();
        });
        service = new EducationPermissionService(jdbc);
    }

    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
    }

    private static UserPrincipal user(long id) {
        return new UserPrincipal(id, "u" + id + "@test", "x", List.of(new SimpleGrantedAuthority("ROLE_USER")), null, 7L);
    }

    private void startRequest() {
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
    }

    @Test
    void outsideARequestEveryCheckReadsTheDatabaseAgain() {
        UserPrincipal teacher = user(1);
        assertThat(service.has(teacher, 5, EducationPermission.PTM_HOST)).isTrue();
        int first = queries.get();
        assertThat(first).isPositive();
        // the permission matrix itself is cached for a few seconds, but the person's roles and campus scope are read on every call
        assertThat(service.has(teacher, 5, EducationPermission.PTM_HOST)).isTrue();
        int perCall = queries.get() - first;
        assertThat(perCall).isPositive();
        assertThat(service.has(teacher, 5, EducationPermission.PTM_HOST)).isTrue();
        assertThat(queries.get()).isEqualTo(first + 2 * perCall);
    }

    @Test
    void insideARequestTheSecondAndLaterChecksCostNothing() {
        startRequest();
        UserPrincipal teacher = user(1);
        assertThat(service.has(teacher, 5, EducationPermission.PTM_HOST)).isTrue();
        int afterFirst = queries.get();
        assertThat(afterFirst).isPositive();

        assertThat(service.has(teacher, 5, EducationPermission.PTM_HOST)).isTrue();
        assertThat(service.has(teacher, 5, EducationPermission.ATTENDANCE_APPROVE)).isFalse();
        assertThat(service.roles(teacher, 5)).isNotEmpty();
        assertThat(service.branchScope(teacher, 5)).isEmpty();
        assertThat(service.branchScope(teacher, 5)).isEmpty();
        // roles, permissions and campus scope are each looked up at most once; the later checks reuse them
        int branchLookup = 1;
        assertThat(queries.get()).isLessThanOrEqualTo(afterFirst + branchLookup);
    }

    @Test
    void entriesAreKeptPerPersonAndPerInstitution() {
        startRequest();
        service.has(user(1), 5, EducationPermission.PTM_HOST);
        int one = queries.get();
        service.has(user(2), 5, EducationPermission.PTM_HOST);
        int two = queries.get();
        service.has(user(1), 6, EducationPermission.PTM_HOST);
        int three = queries.get();
        assertThat(two).isGreaterThan(one);
        assertThat(three).isGreaterThan(two);
        service.has(user(1), 5, EducationPermission.PTM_HOST);
        service.has(user(2), 5, EducationPermission.PTM_HOST);
        assertThat(queries.get()).isEqualTo(three);
    }

    @Test
    void clearingTheRequestCacheForcesAFreshLookup() {
        startRequest();
        UserPrincipal teacher = user(1);
        service.has(teacher, 5, EducationPermission.PTM_HOST);
        int cached = queries.get();
        service.has(teacher, 5, EducationPermission.PTM_HOST);
        assertThat(queries.get()).isEqualTo(cached);

        ReflectionTestUtils.invokeMethod(service, "clearRequestCache");
        service.has(teacher, 5, EducationPermission.PTM_HOST);
        assertThat(queries.get()).isGreaterThan(cached);
    }

    @Test
    void aCallerWithoutAnIdentityGetsNothingAndNeverTouchesTheDatabase() {
        startRequest();
        assertThat(service.roles(null, 5)).isEmpty();
        assertThat(service.permissions(null, 5)).isEmpty();
        assertThat(service.branchScope(null, 5)).isEmpty();
        assertThat(queries.get()).isZero();
    }
}
