package com.manacommunity.api.support;

import org.springframework.security.test.context.support.WithSecurityContext;

import java.lang.annotation.*;

/**
 * Custom annotation that creates a real {@link com.manacommunity.api.security.UserPrincipal}
 * in the security context, allowing tests to call {@code principal.getId()}.
 *
 * Usage:
 *   @WithMockUserPrincipal                           // id=1, ADMIN
 *   @WithMockUserPrincipal(role = "SUPER_ADMIN")     // super admin
 *   @WithMockUserPrincipal(id = 5, role = "MEMBER")  // specific member
 */
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.METHOD, ElementType.TYPE})
@WithSecurityContext(factory = WithMockUserPrincipalSecurityContextFactory.class)
public @interface WithMockUserPrincipal {
    long id() default 1L;
    String email() default "admin@test.com";
    /** The society the person is signed in to; 0 for none. */
    long communityId() default 0L;
    String role() default "ADMIN";
    String[] permissions() default {};
}
