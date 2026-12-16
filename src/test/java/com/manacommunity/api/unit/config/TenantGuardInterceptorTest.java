package com.manacommunity.api.unit.config;

import com.manacommunity.api.config.datasource.TenantConnectionGuard;
import com.manacommunity.api.config.datasource.TenantGuardInterceptor;
import com.manacommunity.api.config.tenant.TenantContext;
import jakarta.servlet.DispatcherType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Tenant guard: login stays reachable when a community is busy")
class TenantGuardInterceptorTest {

    private static final long COMMUNITY = 2L;
    private static final int LIMIT = 6; // above the pool-derived floor (15 * 0.30), so the minimum is what applies

    private TenantConnectionGuard guard;
    private TenantGuardInterceptor interceptor;

    @BeforeEach
    void setUp() {
        guard = new TenantConnectionGuard();
        ReflectionTestUtils.setField(guard, "minimumTenantConcurrentRequests", LIMIT);
        interceptor = new TenantGuardInterceptor(guard);
        ReflectionTestUtils.setField(interceptor, "acquireTimeoutMs", 0L);
        TenantContext.setContext(TenantContext.builder().communityId(COMMUNITY).build());
    }

    @AfterEach
    void clear() {
        TenantContext.clear();
    }

    private MockHttpServletRequest get(String uri) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", uri);
        request.setRequestURI(uri);
        return request;
    }

    private boolean enter(MockHttpServletRequest request, MockHttpServletResponse response) throws Exception {
        return interceptor.preHandle(request, response, new Object());
    }

    private void fillCommunity() throws Exception {
        for (int i = 0; i < LIMIT; i++) {
            assertThat(enter(get("/api/sports/anything/" + i), new MockHttpServletResponse())).isTrue();
        }
        assertThat(guard.getInflight(COMMUNITY)).isEqualTo(LIMIT);
    }

    @Test
    @DisplayName("an ordinary request is rejected with 503 once the community is full")
    void ordinaryRequestsAreLimited() throws Exception {
        fillCommunity();
        MockHttpServletResponse response = new MockHttpServletResponse();
        assertThat(enter(get("/api/sports/auction/live"), response)).isFalse();
        assertThat(response.getStatus()).isEqualTo(503);
    }

    @Test
    @DisplayName("login, logout and the session bootstrap calls still get through, and take no slot")
    void sessionCallsBypassTheLimit() throws Exception {
        fillCommunity();
        for (String uri : new String[]{"/api/auth/login", "/api/auth/logout", "/api/auth/public-key",
                "/api/auth/communities", "/api/users/me", "/api/profile"}) {
            MockHttpServletRequest request = get(uri);
            MockHttpServletResponse response = new MockHttpServletResponse();
            assertThat(enter(request, response)).as(uri).isTrue();
            assertThat(response.getStatus()).as(uri).isEqualTo(200);
            interceptor.afterCompletion(request, response, new Object(), null);
        }
        assertThat(guard.getInflight(COMMUNITY)).isEqualTo(LIMIT); // neither taken nor freed
    }

    @Test
    @DisplayName("paths that only look like auth paths are still limited")
    void lookalikePathsAreLimited() throws Exception {
        fillCommunity();
        for (String uri : new String[]{"/api/authors", "/api/auth/../sports/x", "/api/users/me/devices",
                "/api/profile/photo", "/api//auth/login", "/api/auth;x=1/../sports"}) {
            assertThat(enter(get(uri), new MockHttpServletResponse())).as(uri).isFalse();
        }
    }

    @Test
    @DisplayName("a request takes one slot and gives it back exactly once")
    void slotIsReleasedOnce() throws Exception {
        MockHttpServletRequest request = get("/api/sports/x");
        assertThat(enter(request, new MockHttpServletResponse())).isTrue();
        assertThat(guard.getInflight(COMMUNITY)).isEqualTo(1);

        MockHttpServletRequest other = get("/api/sports/y");
        assertThat(enter(other, new MockHttpServletResponse())).isTrue();
        assertThat(guard.getInflight(COMMUNITY)).isEqualTo(2);

        interceptor.afterCompletion(request, new MockHttpServletResponse(), new Object(), null);
        interceptor.afterCompletion(request, new MockHttpServletResponse(), new Object(), null); // a repeat must not free the other's slot
        assertThat(guard.getInflight(COMMUNITY)).isEqualTo(1);
    }

    @Test
    @DisplayName("an async re-dispatch does not take a second slot")
    void asyncDispatchTakesNoSecondSlot() throws Exception {
        MockHttpServletRequest request = get("/api/files/users/1/photo.jpg");
        assertThat(enter(request, new MockHttpServletResponse())).isTrue();
        request.setDispatcherType(DispatcherType.ASYNC);
        assertThat(enter(request, new MockHttpServletResponse())).isTrue();
        assertThat(guard.getInflight(COMMUNITY)).isEqualTo(1);

        interceptor.afterCompletion(request, new MockHttpServletResponse(), new Object(), null);
        assertThat(guard.getInflight(COMMUNITY)).isZero();
    }

    @Test
    @DisplayName("a rejected request leaves nothing to release")
    void rejectedRequestHoldsNoSlot() throws Exception {
        fillCommunity();
        MockHttpServletRequest request = get("/api/sports/auction/live");
        assertThat(enter(request, new MockHttpServletResponse())).isFalse();
        interceptor.afterCompletion(request, new MockHttpServletResponse(), new Object(), null);
        assertThat(guard.getInflight(COMMUNITY)).isEqualTo(LIMIT);
    }

    @Test
    @DisplayName("concurrent streaming handoff releases the slot once without leaking on client abort or /error")
    void concurrentHandlingReleasesSlotWithoutDoubleRelease() throws Exception {
        MockHttpServletRequest request = get("/api/files/users/14/gallery/original/photo.jpg");
        assertThat(enter(request, new MockHttpServletResponse())).isTrue();

        MockHttpServletRequest other = get("/api/posts/stream");
        assertThat(enter(other, new MockHttpServletResponse())).isTrue();
        assertThat(guard.getInflight(COMMUNITY)).isEqualTo(2);

        interceptor.afterConcurrentHandlingStarted(request, new MockHttpServletResponse(), new Object());
        assertThat(guard.getInflight(COMMUNITY)).isEqualTo(1);

        // Neither an error dispatch nor a later afterCompletion may decrement the other request's slot.
        request.setDispatcherType(DispatcherType.ERROR);
        request.setRequestURI("/error");
        assertThat(enter(request, new MockHttpServletResponse())).isTrue();
        interceptor.afterCompletion(request, new MockHttpServletResponse(), new Object(), null);
        assertThat(guard.getInflight(COMMUNITY)).isEqualTo(1);
    }

    @Test
    @DisplayName("filter-level backstop releaseIfHeld frees an uncompleted slot exactly once")
    void releaseIfHeldBackstopFreesOnce() throws Exception {
        MockHttpServletRequest request = get("/api/v1/communities/2/pilot-config");
        assertThat(enter(request, new MockHttpServletResponse())).isTrue();
        assertThat(guard.getInflight(COMMUNITY)).isEqualTo(1);

        TenantGuardInterceptor.releaseIfHeld(request, guard);
        TenantGuardInterceptor.releaseIfHeld(request, guard);
        assertThat(guard.getInflight(COMMUNITY)).isZero();
    }
}
