package com.manacommunity.api.privacy;

import com.manacommunity.api.healthcare.service.CaregiverConsentService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The web app's health pages open only once the HEALTH_RECORDS consent can be read back as granted. */
@ExtendWith(MockitoExtension.class)
class HealthRecordsConsentTest {

    private static final long USER = 42L;

    @Mock private LoggedInUserService loggedInUserService;
    @Mock private ConsentRecordRepository consents;
    @Mock private PrivacyNoticeMetadata notice;
    @Mock private CaregiverConsentService caregivers;
    @Mock private UserPrincipal principal;
    @InjectMocks private PrivacyController controller;

    @BeforeEach
    void signIn() {
        AppUser user = new AppUser();
        user.setId(USER);
        when(loggedInUserService.resolve(principal)).thenReturn(user);
    }

    @Test
    void grantingSavesTheConsent() {
        when(consents.findFirstByUserIdAndConsentPurposeOrderByCreatedAtDesc(USER, "HEALTH_RECORDS"))
                .thenReturn(Optional.empty());

        var response = controller.updateConsent(Map.of("purpose", "HEALTH_RECORDS", "granted", true),
                principal, new MockHttpServletRequest());

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        ArgumentCaptor<ConsentRecord> saved = ArgumentCaptor.forClass(ConsentRecord.class);
        verify(consents).save(saved.capture());
        assertThat(saved.getValue().getConsentPurpose()).isEqualTo("HEALTH_RECORDS");
        assertThat(saved.getValue().getGranted()).isTrue();
    }

    @Test
    void itIsNotGrantedUntilTheUserSaysSo() {
        when(consents.findLatestPerPurposeForUser(USER)).thenReturn(List.of());

        assertThat(controller.getMyConsents(principal).getBody())
                .filteredOn(row -> "HEALTH_RECORDS".equals(row.get("id")))
                .singleElement()
                .satisfies(row -> assertThat(row.get("granted")).isEqualTo(false));
    }

    @Test
    void withdrawingCaregiverAccessRemovesEveryCaregiver() {
        when(consents.findFirstByUserIdAndConsentPurposeOrderByCreatedAtDesc(USER, "CAREGIVER_ACCESS"))
                .thenReturn(Optional.empty());

        controller.revokeConsent("CAREGIVER_ACCESS", principal, new MockHttpServletRequest());

        verify(caregivers).revokeAllForPatient(USER);
    }

    @Test
    void anUnknownPurposeIsStillRefused() {
        var response = controller.updateConsent(Map.of("purpose", "SOMETHING_ELSE", "granted", true),
                principal, new MockHttpServletRequest());

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        verify(consents, never()).save(any());
    }
}
