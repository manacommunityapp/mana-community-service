package com.manacommunity.api.config;

import org.springframework.core.env.Environment;
import com.manacommunity.api.security.HeldFeatureGuard;
import com.manacommunity.api.config.datasource.TenantGuardInterceptor;
import com.manacommunity.api.platform.idempotency.IdempotencyInterceptor;
import com.manacommunity.api.versioning.AppVersionGatingInterceptor;
import com.manacommunity.api.versioning.DeprecationHeaderInterceptor;
import com.manacommunity.platform.ratelimit.RateLimitInterceptor;
import com.manacommunity.api.security.RecordSocietyGuard;
import jakarta.persistence.EntityManagerFactory;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.web.filter.ShallowEtagHeaderFilter;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.Arrays;

@Configuration
@RequiredArgsConstructor
public class WebConfig implements WebMvcConfigurer {

    @Value("${app.cors.allowed-origins}")
    private String allowedOrigins;

    private final IdempotencyInterceptor idempotencyInterceptor;
    private final RateLimitInterceptor rateLimitInterceptor;
    private final DeprecationHeaderInterceptor deprecationHeaderInterceptor;
    private final AppVersionGatingInterceptor appVersionGatingInterceptor;
    private final TenantGuardInterceptor tenantGuardInterceptor;
    private final ObjectProvider<EntityManagerFactory> entityManagerFactory;
    private final Environment environment;

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        String[] origins = Arrays.stream(allowedOrigins.split(","))
                .map(String::trim)
                .toArray(String[]::new);
        // Swagger / OpenAPI docs — same origins as the API, not a blanket wildcard
        registry.addMapping("/swagger-ui.html").allowedOrigins(origins);
        registry.addMapping("/v3/api-docs/**").allowedOrigins(origins);
    }

    /**
     * Adds conditional-response support for the analytics snapshots. A browser that
     * already holds the previous dashboard body revalidates with If-None-Match and
     * gets a cheap 304 instead of the multi-megabyte JSON payload.
     */
    @Bean
    public FilterRegistrationBean<ShallowEtagHeaderFilter> analyticsEtagFilter() {
        FilterRegistrationBean<ShallowEtagHeaderFilter> registration = new FilterRegistrationBean<>();
        registration.setFilter(new ShallowEtagHeaderFilter());
        registration.addUrlPatterns("/api/sports/analytics/*");
        registration.setName("analyticsEtagFilter");
        registration.setOrder(Ordered.LOWEST_PRECEDENCE - 10);
        return registration;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(tenantGuardInterceptor).addPathPatterns("/api/**", "/error");
        registry.addInterceptor(idempotencyInterceptor).addPathPatterns("/api/**");
        registry.addInterceptor(rateLimitInterceptor).addPathPatterns("/api/**");
        registry.addInterceptor(deprecationHeaderInterceptor).addPathPatterns("/api/**");
        registry.addInterceptor(appVersionGatingInterceptor).addPathPatterns("/api/**");
        registry.addInterceptor(new HeldFeatureGuard(environment)).addPathPatterns("/api/**");
        entityManagerFactory.ifAvailable(factory ->
                registry.addInterceptor(new RecordSocietyGuard(factory)).addPathPatterns("/api/**"));
    }
}
