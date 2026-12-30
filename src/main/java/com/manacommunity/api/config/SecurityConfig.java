package com.manacommunity.api.config;

import static com.manacommunity.api.constants.PermissionConstants.*;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.security.web.header.writers.StaticHeadersWriter;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.authentication.www.BasicAuthenticationEntryPoint;
import com.manacommunity.api.security.JwtAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.Arrays;
import java.util.List;
import org.springframework.http.HttpMethod;

/**
 * BUG FIXES applied:
 *
 * 1. SecurityConfig was package-private — Spring Security requires public
 *    configuration beans to be visible. Made public.
 *
 * 2. No UserDetailsService was defined. Spring Security needs one to load
 *    authenticated users via @AuthenticationPrincipal. Without it, all
 *    protected endpoints would fail with 403 even after login.
 *    Added a UserDetailsService bean that loads AppUser by email and wraps
 *    it in our UserPrincipal.
 *
 * 3. pom.xml has `spring-boot-starter-webmvc` AND `spring-boot-starter-web`
 *    — these conflict/duplicate. The web starter already includes webmvc.
 *    Note left for developer; the webmvc dependency should be removed from pom.
 *
 * 4. Deprecated chained API (http.cors().and().csrf()) used — updated to
 *    Spring Security 6.x lambda DSL.
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity(prePostEnabled = true)
public class SecurityConfig { // BUG FIX: was package-private

    @Autowired
    private AppUserRepository userRepository;

    @Autowired
    private JwtAuthenticationFilter jwtAuthenticationFilter;

    @Autowired
    private com.manacommunity.api.config.tenant.TenantFilter tenantFilter;

    @Autowired
    private com.manacommunity.api.security.RestAuthenticationEntryPoint restAuthenticationEntryPoint;

    @Autowired
    private com.manacommunity.api.security.RestAccessDeniedHandler restAccessDeniedHandler;

    @Value("${app.cors.allowed-origins}")
    private List<String> allowedOrigins;

    /**
     * DPDP Act 2023 / Security gap: enforce HTTPS in non-local environments.
     * Set app.security.require-https=true in production / staging application.properties.
     * Default false keeps local dev on HTTP.
     */
    @Value("${app.security.require-https:false}")
    private boolean requireHttps;

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    /**
     * A {@code @Component} Filter is auto-registered by Spring Boot as a GLOBAL
     * servlet filter for every request — in addition to where the security chains
     * place it via {@code addFilterBefore}. That duplicate run muddies the docs
     * chain's auth handling (anonymous docs requests came back 403 instead of the
     * 401 a browser needs to show its Basic-auth prompt). Disabling the auto
     * registration makes the JWT filter run ONLY inside the security chains.
     */
    @Bean
    public FilterRegistrationBean<JwtAuthenticationFilter> jwtFilterAutoRegistrationDisabler(
            JwtAuthenticationFilter filter) {
        FilterRegistrationBean<JwtAuthenticationFilter> registration =
                new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    /**
     * Disable auto-registration of TenantFilter as a raw servlet filter so that it
     * executes strictly inside the security filter chains AFTER JwtAuthenticationFilter,
     * ensuring that tenant authorization is anchored to the authenticated user identity.
     */
    @Bean
    public FilterRegistrationBean<com.manacommunity.api.config.tenant.TenantFilter> tenantFilterAutoRegistrationDisabler(
            com.manacommunity.api.config.tenant.TenantFilter filter) {
        FilterRegistrationBean<com.manacommunity.api.config.tenant.TenantFilter> registration =
                new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }

    /**
     * BUG FIX: Missing UserDetailsService — required for Spring Security to
     * authenticate users and populate @AuthenticationPrincipal.
     */
    @Bean
    public UserDetailsService userDetailsService() {
        return email -> {
            AppUser user = userRepository.findByEmail(email)
                    .orElseThrow(() -> new UsernameNotFoundException("User not found: " + email));
            return new UserPrincipal(
                    user.getId(),
                    user.getEmail(),
                    user.getPasswordHash(),
                    List.of(new SimpleGrantedAuthority("ROLE_" + user.getRole())),
                    user
            );
        };
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        List<String> origins = (allowedOrigins != null)
                ? allowedOrigins.stream()
                        .flatMap(o -> Arrays.stream(o.split(",")))
                        .map(String::trim)
                        .filter(s -> !s.isEmpty())
                        .distinct()
                        .toList()
                : List.of();
        config.setAllowedOrigins(origins);
        config.setAllowedMethods(Arrays.asList("GET", "POST", "PUT", "DELETE", "PATCH", "OPTIONS"));
        config.setAllowedHeaders(Arrays.asList(
                "Authorization", "Content-Type", "X-Requested-With", "Accept",
                "Idempotency-Key", "X-Idempotency-Key", "X-XSRF-TOKEN",
                "X-Community-ID", "X-Organization-Id", "X-Tenant-ID",
                "X-Tower-Id", "X-Flat-Id", "X-Property-Id", "X-User-Id",
                "X-Correlation-Id", "X-Correlation-ID", "X-Request-Id",
                "X-Platform", "X-App-Version", "X-Network-Type", "X-Gate-Device", "X-Device-Id", "X-Device-Secret",
                "X-Trace-Id", "X-Anonymized-Society-ID",
                "traceparent", "tracestate", "baggage"
        ));
        config.setExposedHeaders(Arrays.asList("Authorization", "Set-Cookie", "X-Correlation-Id", "traceparent"));
        config.setAllowCredentials(true);
        config.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }

    /**
     * Dedicated security chain for the API docs / Swagger UI, scoped (via
     * {@code securityMatcher}) to the docs paths ONLY. It is restricted to
     * SUPER_ADMIN and accepts BOTH:
     *   • a SUPER_ADMIN Bearer JWT (programmatic / curl), and
     *   • HTTP Basic auth (the browser prompts for the super-admin's email +
     *     password and resends them for the UI's follow-up requests).
     *
     * Basic auth is what makes Swagger reachable from a browser in EVERY
     * environment (a plain navigation carries no JWT). It authenticates against
     * the app's own users via the existing UserDetailsService + PasswordEncoder.
     * The JSON/JWT API is untouched — Basic auth is confined to these paths.
     */
    @Bean
    @Order(1)
    public SecurityFilterChain docsFilterChain(HttpSecurity http) throws Exception {
        http
            .securityMatcher(
                "/swagger-ui.html",
                "/swagger-ui/**",
                "/v3/api-docs/**",
                "/swagger-resources/**",
                "/webjars/**"
            )
            .cors(cors -> cors.configurationSource(corsConfigurationSource()))
            .csrf(csrf -> csrf.disable())
            .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            // Bearer JWT path (super-admin token) — same filter as the main chain.
            .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
            .addFilterAfter(tenantFilter, JwtAuthenticationFilter.class)
            .authorizeHttpRequests(auth -> auth.anyRequest().hasRole(ROLE_SUPER_ADMIN))
            // Browser path — prompts for the super-admin's app credentials.
            .httpBasic(basic -> basic.authenticationEntryPoint(docsAuthEntryPoint()))
            // Send 401 (not 403) for an unauthenticated request so the browser shows
            // its Basic-auth login dialog. Without this the anonymous access-denied
            // path returns 403, which browsers do NOT prompt on.
            .exceptionHandling(ex -> ex.authenticationEntryPoint(docsAuthEntryPoint()));
        return http.build();
    }

    /** 401 entry point that triggers the browser's Basic-auth credential prompt. */
    private AuthenticationEntryPoint docsAuthEntryPoint() {
        BasicAuthenticationEntryPoint entryPoint = new BasicAuthenticationEntryPoint();
        entryPoint.setRealmName("ManaCommunity API Docs");
        return entryPoint;
    }

    @Bean
    @Order(2)
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        // BUG FIX: Updated to Spring Security 6 lambda DSL (non-deprecated)
        http
            .cors(cors -> cors.configurationSource(corsConfigurationSource()))
            // CSRF protection for cookie-authenticated web sessions is enforced by
            // CsrfDoubleSubmitFilter (Double-Submit Cookie Pattern with XSRF-TOKEN).
            // We disable Spring Security's internal CSRF mechanism to avoid duplicate token repositories.
            .csrf(csrf -> csrf.disable())
            // Stateless: never create or rely on an HTTP session — mitigates session
            // fixation / hijacking and keeps the API horizontally scalable.
            .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            // Security response headers.
            .headers(headers -> headers
                // Clickjacking: refuse to be framed (X-Frame-Options + CSP frame-ancestors).
                .frameOptions(frame -> frame.deny())
                .contentSecurityPolicy(csp -> csp.policyDirectives(
                        "default-src 'self'; script-src 'self' 'unsafe-inline'; style-src 'self' 'unsafe-inline' https://fonts.googleapis.com; font-src 'self' https://fonts.gstatic.com data:; img-src 'self' data: https:; frame-ancestors 'none'; object-src 'none'; base-uri 'self'"))
                // Force HTTPS for a year once served over TLS.
                .httpStrictTransportSecurity(hsts -> hsts
                        .includeSubDomains(true).maxAgeInSeconds(31_536_000))
                // Don't leak full URLs in the Referer header cross-origin.
                .referrerPolicy(rp -> rp.policy(
                        ReferrerPolicyHeaderWriter.ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN))
                // Lock down powerful browser features by default.
                .addHeaderWriter(new StaticHeadersWriter(
                        "Permissions-Policy", "geolocation=(), microphone=(), camera=()"))
                // (X-Content-Type-Options: nosniff is on by default.)
            )
            .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
            .addFilterAfter(tenantFilter, JwtAuthenticationFilter.class)
            // View-only admins and auditors may look but not change or (mostly) download, on every endpoint.
            .addFilterAfter(new com.manacommunity.api.rbac.presets.ReadOnlyRoleFilter(), JwtAuthenticationFilter.class)
            // Render filter-level auth failures (missing/invalid token, forbidden)
            // in the same ErrorResponse envelope as @RestControllerAdvice, instead
            // of Spring's default BasicErrorController body (no errorCode/message/
            // correlationId). Method-security @PreAuthorize denials still flow
            // through GlobalExceptionHandler and produce the identical shape.
            .exceptionHandling(ex -> ex
                    .authenticationEntryPoint(restAuthenticationEntryPoint)
                    .accessDeniedHandler(restAccessDeniedHandler))
            .authorizeHttpRequests(auth -> auth
                // The container's ERROR dispatch (e.g. a 401 from the docs chain's
                // sendError) re-enters the security filter; permit it so the original
                // status is preserved instead of being flipped to 403.
                .requestMatchers("/error").permitAll()
                // Actuator: health + info are public so the load balancer / EC2 health
                // check can probe liveness; metrics, prometheus and any other actuator
                // endpoint leak internals, so they are SUPER_ADMIN-only (a self-hosted
                // Prometheus scrapes /actuator/prometheus with a SUPER_ADMIN bearer token).
                .requestMatchers("/actuator/health/**", "/actuator/info").permitAll()
                .requestMatchers("/actuator/**").hasRole(ROLE_SUPER_ADMIN)
                // Swagger / API-docs are handled by the dedicated docsFilterChain above.
                // Seeding, architecture introspection, logs, release safety, integration health, and platform ops are strictly SUPER_ADMIN-only.
                .requestMatchers("/api/admin/seed/**",
                        "/api/admin/ops/**",
                        "/api/platform/ops/**",
                        "/api/v1/platform/**",
                        "/api/architecture/**",
                        "/api/admin/logs/**",
                        "/api/admin/log-types",
                        "/api/admin/system-stats",
                        "/api/admin/db-schema/**",
                        "/api/admin/api-catalog",
                        "/api/v1/release/**",
                        "/api/v1/integrations/health",
                        "/api/v1/integrations/webhooks/**").hasRole(ROLE_SUPER_ADMIN)
                .requestMatchers("/api/auth/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/public/v1/explore", "/api/public/v1/explore/**").permitAll()
                .requestMatchers("/api/dev/sqs/**").hasAnyRole(ROLE_SUPER_ADMIN, ROLE_ADMIN)
                // Payment Webhooks from external gateways (Razorpay, Stripe, Cashfree)
                .requestMatchers("/api/finance/webhooks/**", "/api/payments/webhooks/**", "/api/v1/payments/webhooks/**", "/api/payments/razorpay/webhook").permitAll()
                // Delivery webhook and dispatch integration routes perform partner HMAC verification themselves.
                // Guard consoles, resident preferences, and community delivery data require a user JWT.
                .requestMatchers(HttpMethod.POST,
                        "/api/v1/partners/delivery/notify",
                        "/api/v1/partners/delivery/express-entry",
                        "/api/v1/partners/delivery/express-entry/batch").permitAll()
                // Insurance partner webhooks: authenticity is enforced by HMAC signature in InsuranceWebhookService.
                .requestMatchers("/api/insurance/webhooks/**").permitAll()
                // Fitbit wearable subscriber webhook: authenticity enforced via X-Fitbit-Signature / verification code.
                .requestMatchers("/api/healthguard/wearables/providers/fitbit/webhook").permitAll()
                // Exotel status callbacks: authenticity enforced via X-Exotel-Token in ExotelWebhookController.
                .requestMatchers("/api/v1/integrations/exotel/webhook/**").permitAll()
                // CRM portal inbound webhook: authenticated by X-Portal-Key header in CposCrmController.
                .requestMatchers(org.springframework.http.HttpMethod.POST, "/api/v1/cpos/crm/leads/inbound").permitAll()
                // Education campus RFID/biometric device event ingestion: authenticated via X-Education-Device and X-Education-Secret headers.
                .requestMatchers(HttpMethod.POST, "/api/education/institutions/*/campus/device-events").permitAll()
                // Education public admission enquiry & guest micro-site portal (verified institutions only).
                .requestMatchers(HttpMethod.GET, "/api/education/public/institutions", "/api/education/public/institutions/*").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/education/public/institutions/*/microsite").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/education/public/institutions/*/enquiries").permitAll()
                // Public check that a generated education document is genuine: GET only, 48-hex unguessable token, minimal fields returned.
                .requestMatchers(HttpMethod.GET, "/api/education/public/documents/verify/*").permitAll()
                // Public careers list on a verified institution's microsite: open postings only, no salary or applicant data.
                .requestMatchers(HttpMethod.GET, "/api/education/public/institutions/*/vacancies").permitAll()
                // Clubhouse counters and lobby displays: authenticated by X-Device-Id and X-Device-Secret in
                // CommunityDeviceService, so a lobby display runs without a staff session. GET only.
                .requestMatchers(HttpMethod.GET, "/api/v1/devices/status", "/api/v1/devices/display/feed").permitAll()
                .requestMatchers("/api/insurance/admin/**").hasAnyRole(ROLE_SUPER_ADMIN, ROLE_ADMIN)
                .requestMatchers("/api/payments/cashfree/admin/**").hasAnyRole(ROLE_SUPER_ADMIN, ROLE_ADMIN)
                // STOMP/WebSocket handshake — the CONNECT frame is authenticated
                // separately by WebSocketConfig's channel interceptor (JWT in the
                // STOMP headers), so the HTTP upgrade itself is permitted.
                .requestMatchers("/ws/**").permitAll()
                // Public email-OTP verification + shareable event lookup that back the
                // secure registration form (the registration POST stays authenticated).
                .requestMatchers("/api/otp/**").permitAll()
                .requestMatchers("/api/sports/events/by-uuid/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/sports/public/**").permitAll()
                .requestMatchers("/api/sports/external-forms/public/**", "/api/integrations/google/forms/**").permitAll()
                // Communities: only the public GET endpoints used by the registration form
                // (list all communities, filter by type, and per-community public info) are open.
                // Communities: explicit public GET endpoints for onboarding/registration lookup ONLY.
                // Never blanket-permit /api/communities/** or /api/community/** (would expose pins, pilot-config, directory, ops).
                .requestMatchers(HttpMethod.GET,
                        "/api/communities",
                        "/api/communities/public/overview",
                        "/api/communities/lookup",
                        "/api/communities/check-unit",
                        "/api/communities/*",
                        "/api/communities/*/blocks",
                        "/api/v1/communities/*/blocks").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/v1/analytics/events", "/api/analytics/events").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/frontend-logs").permitAll()
                .requestMatchers("/api/admin/email/**").hasAnyRole(ROLE_SUPER_ADMIN, ROLE_ADMIN, ROLE_COMMUNITY_ADMIN, ROLE_SPORTS_ADMIN)
                .requestMatchers(org.springframework.http.HttpMethod.GET, "/api/email/templates/assets/**").permitAll()
                .requestMatchers("/api/email/**").hasAnyRole(ROLE_SUPER_ADMIN, ROLE_ADMIN, ROLE_SPORTS_ADMIN)
                .requestMatchers("/api/tournament/**").authenticated()
                // AI Chat Agent — requires authentication; the controller itself
                // validates community membership and active status.
                // File and media streaming REQUIRES a valid token. These paths serve
                // KYC documents, payment screenshots and private galleries keyed by
                // sequential integer ids, so anonymous access let anyone enumerate and
                // download every tenant's files. Browsers can no longer load these URLs
                // from a bare <img src> — the frontend must fetch them with the
                // Authorization header (or use a presigned S3 URL).
                .requestMatchers(HttpMethod.GET, "/api/files/**").authenticated()
                .requestMatchers(HttpMethod.GET, "/api/media/**").authenticated()
                // Health Directory & Public Camps / Triage
                .requestMatchers(HttpMethod.GET, "/api/health/providers/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/health/specialties/**").permitAll()
                // Mana Fresh & Kitchen: Public GET endpoints for city serviceability and catalog browsing
                .requestMatchers(HttpMethod.GET, "/api/v1/fresh/cities", "/api/v1/fresh/service-zones", "/api/v1/fresh/serviceability").permitAll()
                .requestMatchers(HttpMethod.GET,
                        "/api/v1/fresh/products", "/api/v1/fresh/products/**",
                        "/api/fresh/products", "/api/fresh/products/**",
                        "/fresh/products", "/fresh/products/**").permitAll()
                .requestMatchers(HttpMethod.GET,
                        "/api/v1/fresh-kitchen/products", "/api/v1/fresh-kitchen/products/**",
                        "/api/fresh-kitchen/products", "/api/fresh-kitchen/products/**",
                        "/fresh-kitchen/products", "/fresh-kitchen/products/**",
                        "/api/v1/fresh-kitchen/batters", "/api/fresh-kitchen/batters", "/fresh-kitchen/batters",
                        "/api/v1/fresh-kitchen/combos", "/api/v1/fresh-kitchen/combos/**",
                        "/api/fresh-kitchen/combos", "/api/fresh-kitchen/combos/**",
                        "/fresh-kitchen/combos", "/fresh-kitchen/combos/**").permitAll()
                .requestMatchers(HttpMethod.GET,
                        "/api/v1/wellness-basket/plans", "/api/wellness-basket/plans", "/wellness-basket/plans").permitAll()
                .requestMatchers("/*.html", "/css/**", "/js/**", "/static/**").permitAll()
                .anyRequest().authenticated()
            );
        if (requireHttps) {
            // Mirror the actuator health/info exemption from authorizeHttpRequests above:
            // the EC2/Lightsail deploy script and any load balancer probe these paths
            // directly over plain HTTP (TLS termination happens at Nginx, in front of
            // this process), so requiring HTTPS here would 302-redirect every health
            // check forever and the app would never be seen as healthy.
            http.requiresChannel(channel -> channel
                    .requestMatchers("/actuator/health/**", "/actuator/info").requiresInsecure()
                    .anyRequest().requiresSecure());
        }

        return http.build();
    }
}
