package com.manacommunity.api.unit.config;

import com.manacommunity.api.security.AuthRateLimitFilter;
import com.manacommunity.api.security.CookieAuthHelper;
import com.manacommunity.api.security.JwtTokenProvider;
import com.manacommunity.api.security.RateLimitFilter;
import com.manacommunity.platform.ratelimit.DistributedRateLimitService;
import com.manacommunity.platform.ratelimit.RateLimitConfig;
import com.manacommunity.platform.ratelimit.RateLimitType;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("People sharing one network address are limited on their own")
class SharedAddressRateLimitTest {

    private static final String BODY = "{\"identifier\":\"Asha@Example.com\",\"encryptedPassword\":\"abc\"}";

    @Test
    void signInIsCountedPerAccountAndTheControllerStillReadsTheBody() throws Exception {
        DistributedRateLimitService limits = mock(DistributedRateLimitService.class);
        var allowed = new DistributedRateLimitService.RateLimitResult(true, 1, 0);
        when(limits.checkIpLimit(any(), eq(RateLimitType.LOGIN_ADDRESS))).thenReturn(allowed);
        when(limits.checkAccountLimit(any(), eq(RateLimitType.LOGIN))).thenReturn(allowed);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/auth/login");
        request.setContent(BODY.getBytes(StandardCharsets.UTF_8));
        request.setRemoteAddr("203.0.113.9");
        List<String> read = new ArrayList<>();
        FilterChain chain = (req, res) -> read.add(new String(req.getInputStream().readAllBytes(), StandardCharsets.UTF_8));

        new AuthRateLimitFilter(true, false, false, limits).doFilter(request, new MockHttpServletResponse(), chain);

        verify(limits).checkAccountLimit("asha@example.com", RateLimitType.LOGIN);
        assertThat(read).containsExactly(BODY);
    }

    @Test
    void anAddressAllowsFarMoreSignInsThanOneAccount() {
        RateLimitConfig config = new RateLimitConfig();
        assertThat(config.forType(RateLimitType.LOGIN_ADDRESS).maxRequests())
                .isGreaterThan(config.forType(RateLimitType.LOGIN).maxRequests() * 10);
    }

    @Test
    void signedInUsersOnOneAddressDoNotShareAnAllowance() throws Exception {
        JwtTokenProvider tokens = mock(JwtTokenProvider.class);
        CookieAuthHelper cookies = mock(CookieAuthHelper.class);
        RateLimitFilter filter = new RateLimitFilter(true, 1, false);
        ReflectionTestUtils.setField(filter, "tokens", tokens);
        ReflectionTestUtils.setField(filter, "cookies", cookies);
        for (long id : new long[] {1L, 2L}) {
            when(tokens.validateToken("t" + id)).thenReturn(true);
            when(tokens.isAccessToken("t" + id)).thenReturn(true);
            when(tokens.getUserId("t" + id)).thenReturn(id);
        }

        assertThat(status(filter, cookies, "t1")).isEqualTo(200);
        assertThat(status(filter, cookies, "t2")).isEqualTo(200);
        assertThat(status(filter, cookies, "t1")).isEqualTo(429);
        // A made-up token is counted against the address, which is new here and then used up.
        assertThat(status(filter, cookies, "forged")).isEqualTo(200);
        assertThat(status(filter, cookies, "forged-again")).isEqualTo(429);
    }

    private static int status(RateLimitFilter filter, CookieAuthHelper cookies, String token) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/notices");
        request.setRemoteAddr("203.0.113.9");
        when(cookies.extractAccessToken(request)).thenReturn(token);
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, (req, res) -> { });
        return response.getStatus();
    }
}
