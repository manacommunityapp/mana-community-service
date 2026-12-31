package com.manacommunity.api.integration;

import com.manacommunity.api.model.Community;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.user.dto.LoginRequest;
import com.manacommunity.api.user.dto.RegisterRequest;
import com.manacommunity.api.user.dto.AuthResponse;
import com.manacommunity.api.support.BaseIntegrationTest;
import com.manacommunity.api.support.TestDataBuilder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.*;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Full-stack integration test for the Auth API.
 * Boots the complete Spring context against a TestContainers PostgreSQL.
 * mock-auth-enabled=true, so any background service calls succeed.
 *
 * Run: mvn failsafe:integration-test  (or -Dgroups=integration)
 */
@DisplayName("Auth API — Integration")
class AuthApiIntegrationTest extends BaseIntegrationTest {

    @Autowired
    private CommunityRepository communityRepository;

    @BeforeEach
    void ensureCommunitySeeded() {
        communityRepository.findByInviteCode("INVITE123").orElseGet(() ->
                communityRepository.save(Community.builder()
                        .name("Test Community")
                        .inviteCode("INVITE123")
                        .type("APARTMENT")
                        .active(true)
                        .build()));
    }

    // ── POST /api/auth/register ───────────────────────────────────────

    @Nested
    @DisplayName("POST /api/auth/register")
    class Register {

        @Test
        @DisplayName("full registration flow returns 201 with token")
        void successfulRegistration() {
            RegisterRequest req = TestDataBuilder.registerRequest();
            // Use a unique email/phone/unit to avoid conflicts across test runs
            String unique = String.valueOf(System.currentTimeMillis() % 1_000_000L);
            req.setEmail("integration_" + unique + "@test.com");
            req.setPhone("9" + String.format("%09d", Long.parseLong(unique)));
            req.setFlatNo("U" + unique);

            AuthResponse responseBody = webTestClient.post()
                    .uri("/api/auth/register")
                    .bodyValue(req)
                    .exchange()
                    .expectStatus().isCreated()
                    .expectBody(AuthResponse.class)
                    .returnResult()
                    .getResponseBody();

            assertThat(responseBody).isNotNull();
            assertThat(responseBody.getToken()).isNotBlank();
        }

        @Test
        @DisplayName("duplicate email returns 409")
        void duplicateEmailReturns409() {
            RegisterRequest req = TestDataBuilder.registerRequest();
            req.setEmail("dup_email_test@test.com");
            req.setPhone("8100000001");
            req.setFlatNo("102");

            webTestClient.post()
                    .uri("/api/auth/register")
                    .bodyValue(req)
                    .exchange()
                    .expectStatus().isCreated();

            req.setPhone("8100000002"); // different phone/flat, same email
            req.setFlatNo("103");
            webTestClient.post()
                    .uri("/api/auth/register")
                    .bodyValue(req)
                    .exchange()
                    .expectStatus().isEqualTo(HttpStatus.CONFLICT);
        }
    }

    // ── POST /api/auth/login ──────────────────────────────────────────

    @Nested
    @DisplayName("POST /api/auth/login")
    class Login {

        @Test
        @DisplayName("wrong password returns 401/4xx")
        void wrongPasswordReturns401() {
            LoginRequest req = TestDataBuilder.loginRequest("admin@manacommunity.com", "wrong_password");
            webTestClient.post()
                    .uri("/api/auth/login")
                    .bodyValue(req)
                    .exchange()
                    .expectStatus().value(status -> assertThat(status).isIn(400, 401, 403));
        }
    }

    // ── Smoke: community list is reachable without auth ───────────────

    @Test
    @DisplayName("GET /api/communities is publicly accessible")
    void publicCommunityEndpoint() {
        webTestClient.get()
                .uri("/api/communities")
                .exchange()
                .expectStatus().isOk();
    }
}
