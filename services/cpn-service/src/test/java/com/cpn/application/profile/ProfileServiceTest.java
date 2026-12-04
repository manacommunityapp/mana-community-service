package com.cpn.application.profile;

import com.cpn.domain.auth.model.Role;
import com.cpn.domain.auth.model.User;
import com.cpn.domain.auth.repository.UserRepository;
import com.cpn.domain.profile.model.Profile;
import com.cpn.domain.profile.repository.ProfileRepository;
import com.cpn.infrastructure.multitenancy.TenantContext;
import com.cpn.infrastructure.security.CustomUserDetails;
import com.cpn.infrastructure.security.CustomUserDetailsService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ProfileServiceTest {

    @Mock
    private ProfileRepository profileRepository;

    @Mock
    private UserRepository userRepository;

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void getProfileByUserId_createsDefaultProfileWhenMissing_andComputesScoreOnUpdate() {
        ProfileService service = new ProfileService(profileRepository);
        UUID userId = UUID.randomUUID();

        when(profileRepository.findByUserId(userId)).thenReturn(Optional.empty());
        when(profileRepository.save(any(Profile.class))).thenAnswer(inv -> inv.getArgument(0));

        Profile created = service.getProfileByUserId(userId);
        assertEquals(userId, created.getUserId());
        assertEquals(85, created.getAiCompletionScore());
        assertTrue(created.isOpenToWork());

        when(profileRepository.findByUserId(userId)).thenReturn(Optional.of(created));
        Profile patch = Profile.builder()
                .headline("Staff Engineer")
                .summary("Distributed systems")
                .location("Hyderabad, India")
                .isOpenToWork(false)
                .build();

        Profile updated = service.updateProfile(userId, patch);
        assertEquals("Staff Engineer", updated.getHeadline());
        assertFalse(updated.isOpenToWork());
        assertEquals(90, updated.getAiCompletionScore());
    }

    @Test
    void customUserDetailsService_enforcesTenantContextAndMapsAuthorities() {
        CustomUserDetailsService detailsService = new CustomUserDetailsService(userRepository);

        assertThrows(UsernameNotFoundException.class,
                () -> detailsService.loadUserByUsername("member@cpn.test"));

        UUID tenantId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        TenantContext.setTenantId(tenantId.toString());

        Role adminRole = Role.builder().name("ADMIN").build();
        User user = User.builder()
                .fullName("CPN Admin")
                .email("admin@cpn.test")
                .password("encoded-pass")
                .isActive(true)
                .roles(Set.of(adminRole))
                .build();
        user.setId(userId);
        user.setTenantId(tenantId);

        when(userRepository.findByEmailAndTenantId("admin@cpn.test", tenantId))
                .thenReturn(Optional.of(user));

        UserDetails loaded = detailsService.loadUserByUsername("admin@cpn.test");
        assertInstanceOf(CustomUserDetails.class, loaded);
        CustomUserDetails cpnUser = (CustomUserDetails) loaded;
        assertEquals(tenantId, cpnUser.getTenantId());
        assertEquals(userId, cpnUser.getUserId());
        assertTrue(cpnUser.getAuthorities().stream()
                .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority())));
    }
}
