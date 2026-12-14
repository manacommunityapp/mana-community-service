package com.manacommunity.api.security;

import com.manacommunity.platform.ratelimit.DistributedRateLimitService;
import com.manacommunity.platform.ratelimit.DistributedRateLimitService.RateLimitResult;
import com.manacommunity.platform.ratelimit.RateLimitConfig;
import com.manacommunity.platform.ratelimit.RateLimitType;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.filter.ForwardedHeaderFilter;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RateLimiterHardeningTest {

    @Test
    void trackedClientsStayBoundedAndTheBusiestIsNotForgotten() throws Exception {
        RateLimitFilter filter = new RateLimitFilter(true, 3, false, 100);
        for (int i = 0; i < 4; i++) {
            call(filter, "10.0.0.1");
        }

        for (int i = 0; i < 1_000; i++) {
            call(filter, "spoofed-" + i);
        }

        assertThat(filter.trackedClients()).isLessThanOrEqualTo(100);
        assertThat(call(filter, "10.0.0.1")).isEqualTo(429);
    }

    @Test
    void jsonLoginIsLimitedPerAccountAndTheBodyStillReachesTheController() throws Exception {
        DistributedRateLimitService limiter = mock(DistributedRateLimitService.class);
        when(limiter.check("10.0.0.9", "asha@example.com", RateLimitType.LOGIN))
                .thenReturn(new RateLimitResult(true, 4, 0));
        String body = "{\"identifier\":\"Asha@Example.com\",\"password\":\"pw\"}";
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/auth/login");
        request.setRemoteAddr("10.0.0.9");
        request.setContentType("application/json");
        request.setContent(body.getBytes(StandardCharsets.UTF_8));
        AtomicReference<String> received = new AtomicReference<>();

        new AuthRateLimitFilter(true, false, false, limiter).doFilter(request, new MockHttpServletResponse(),
                (req, res) -> received.set(new String(req.getInputStream().readAllBytes(), StandardCharsets.UTF_8)));

        verify(limiter).check("10.0.0.9", "asha@example.com", RateLimitType.LOGIN);
        assertThat(received.get()).isEqualTo(body);
    }

    @Test
    void aCallerCannotPickItsOwnAddressThroughTheForwardedHeaderFilter() throws Exception {
        DistributedRateLimitService limiter = mock(DistributedRateLimitService.class);
        when(limiter.check("203.0.113.5", "203.0.113.5", RateLimitType.LOGIN))
                .thenReturn(new RateLimitResult(true, 4, 0));
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/auth/login");
        // The caller sent "127.0.0.1"; Nginx appended the address it really came from.
        request.addHeader("X-Forwarded-For", "127.0.0.1, 203.0.113.5");
        AuthRateLimitFilter limit = new AuthRateLimitFilter(true, true, true, limiter);

        new ForwardedHeaderFilter().doFilter(request, new MockHttpServletResponse(),
                (req, res) -> limit.doFilter(req, res, (r, s) -> {
                }));

        verify(limiter).check("203.0.113.5", "203.0.113.5", RateLimitType.LOGIN);
    }

    @Test
    void anOversizedAccountNameIsCutToAnAddressLength() throws Exception {
        DistributedRateLimitService limiter = mock(DistributedRateLimitService.class);
        String cut = "a".repeat(254);
        when(limiter.check("10.0.0.9", cut, RateLimitType.LOGIN)).thenReturn(new RateLimitResult(true, 4, 0));
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/auth/login");
        request.setRemoteAddr("10.0.0.9");
        request.setContentType("application/json");
        request.setContent(("{\"identifier\":\"" + "a".repeat(5_000) + "\"}").getBytes(StandardCharsets.UTF_8));

        new AuthRateLimitFilter(true, false, false, limiter).doFilter(request, new MockHttpServletResponse(),
                (req, res) -> {
                });

        verify(limiter).check("10.0.0.9", cut, RateLimitType.LOGIN);
    }

    @Test
    void finishedInMemoryCountersAreSweptOut() {
        RateLimitConfig config = new RateLimitConfig();
        // A window of no length, so every counter is finished as soon as it is made.
        config.setLogin(new RateLimitConfig.EndpointLimit(5, 0));
        DistributedRateLimitService service = new DistributedRateLimitService(null, config);

        for (int i = 0; i < 20_000; i++) {
            service.checkAccountLimit("someone-" + i, RateLimitType.LOGIN);
        }

        assertThat(service.memoryBucketCount()).isLessThan(20_000);
    }

    private static int call(RateLimitFilter filter, String address) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/anything");
        request.setRemoteAddr(address);
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, (req, res) -> {
        });
        return response.getStatus();
    }
}
