package com.manacommunity.api.unit.tenant;

import com.manacommunity.api.config.tenant.HibernateTenantFilterAspect;
import com.manacommunity.api.config.tenant.TenantContext;
import com.manacommunity.api.config.tenant.TenantFilter;
import com.manacommunity.api.config.tenant.TransactionOrderingConfig;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.platform.tenant.TenantContextHolder;
import com.manacommunity.api.platform.tenant.TenantSecurityFilter;
import com.manacommunity.api.security.CommunityMembershipService;
import com.manacommunity.api.security.SecurityErrorWriter;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import jakarta.persistence.EntityManagerFactory;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.EnableAspectJAutoProxy;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** What only shows up when Spring does the wiring, rather than a test calling constructors itself. */
class TenancyWiringTest {

    @AfterEach
    void clear() {
        TenantContext.clear();
        TenantContextHolder.clear();
        SecurityContextHolder.clearContext();
    }

    @Test
    void springBuildsTenantFilterWithItsDependencies() throws Exception {
        CommunityMembershipService memberships = mock(CommunityMembershipService.class);
        SecurityErrorWriter errors = mock(SecurityErrorWriter.class);
        try (var context = new AnnotationConfigApplicationContext()) {
            context.registerBean(CommunityMembershipService.class, () -> memberships);
            context.registerBean(SecurityErrorWriter.class, () -> errors);
            context.registerBean(AppUserRepository.class, () -> mock(AppUserRepository.class));
            context.register(TenantFilter.class);
            context.refresh();

            signIn(principal(100L, null));
            MockHttpServletRequest request = new MockHttpServletRequest();
            request.addHeader(TenantFilter.COMMUNITY_HEADER, "200");
            FilterChain chain = mock(FilterChain.class);

            context.getBean(TenantFilter.class).doFilter(request, new MockHttpServletResponse(), chain);

            verify(chain, never()).doFilter(any(), any());
            verify(errors).write(any(), any(), any(), eq("TENANT_ACCESS_DENIED"), anyString());
        }
    }

    @Test
    void tenantSettingsAreAppliedInsideTheTransaction() {
        try (var context = new AnnotationConfigApplicationContext(AspectConfig.class)) {
            TenantContext.setTenant(1L, 7L);

            context.getBean(Work.class).run();

            // The RLS community and the statement timeout.
            assertThat(context.getBean(AspectConfig.class).transactionActive).containsExactly(true, true);
        }
    }

    @Test
    void secondTenantFilterFollowsWhatTheFirstResolved() throws Exception {
        signIn(principal(100L, null));
        TenantContext.setTenant(1L, 300L);
        TenantContext.setUnitContext(31L, "C", 3003L, 42L);
        AtomicReference<Long> community = new AtomicReference<>();
        AtomicReference<Long> flat = new AtomicReference<>();

        new TenantSecurityFilter().doFilter(new MockHttpServletRequest(), new MockHttpServletResponse(), (req, res) -> {
            community.set(TenantContextHolder.get());
            flat.set(TenantContextHolder.getFlatId());
        });

        assertThat(community.get()).isEqualTo(300L);
        assertThat(flat.get()).isEqualTo(3003L);
    }

    private static UserPrincipal principal(Long communityId, Long towerId) {
        Community community = Community.builder().id(communityId).name("C").build();
        AppUser user = AppUser.builder().id(42L).email("r@example.com").role("USER").community(community).build();
        return new UserPrincipal(42L, user.getEmail(), "n/a", List.of(new SimpleGrantedAuthority("ROLE_USER")),
                user, communityId, towerId, null);
    }

    private static void signIn(UserPrincipal principal) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
    }

    static class Work {
        @Transactional
        public void run() {
        }
    }

    @Configuration
    @EnableAspectJAutoProxy(proxyTargetClass = true)
    @Import({TransactionOrderingConfig.class, HibernateTenantFilterAspect.class})
    static class AspectConfig {
        final List<Boolean> transactionActive = new ArrayList<>();

        @Bean
        Work work() {
            return new Work();
        }

        @Bean
        EntityManagerFactory entityManagerFactory() {
            return mock(EntityManagerFactory.class);
        }

        @Bean
        JdbcTemplate jdbcTemplate() {
            JdbcTemplate jdbc = mock(JdbcTemplate.class);
            when(jdbc.queryForObject(anyString(), eq(String.class), any(Object[].class))).thenAnswer(call -> {
                transactionActive.add(TransactionSynchronizationManager.isActualTransactionActive());
                return "";
            });
            return jdbc;
        }

        @Bean
        PlatformTransactionManager transactionManager() {
            return new AbstractPlatformTransactionManager() {
                @Override
                protected Object doGetTransaction() {
                    return new Object();
                }

                @Override
                protected void doBegin(Object transaction, TransactionDefinition definition) {
                }

                @Override
                protected void doCommit(DefaultTransactionStatus status) {
                }

                @Override
                protected void doRollback(DefaultTransactionStatus status) {
                }
            };
        }
    }
}
