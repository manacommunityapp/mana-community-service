package com.manacommunity.api.notification;

import com.manacommunity.api.dto.push.ExpoPushMessage;
import com.manacommunity.api.model.PushToken;
import com.manacommunity.api.repository.PushTokenRepository;
import com.manacommunity.api.service.impl.ExpoPushServiceImpl;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestTemplate;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@DisplayName("Push notifications reach the app that can open them")
class PushTokenAppTest {

    private static PushToken token(String value, String app) {
        return PushToken.builder().token("ExponentPushToken[" + value + "]").platform("android").app(app).build();
    }

    @Test
    @DisplayName("A doctor's notice goes to Health Pro and to old tokens, not to their Community app")
    @SuppressWarnings({"unchecked", "rawtypes"})
    void onlyTheRightApp() {
        PushTokenRepository tokens = mock(PushTokenRepository.class);
        RestTemplate http = mock(RestTemplate.class);
        when(tokens.findByUserIdAndActiveTrue(5L)).thenReturn(List.of(token("hp", "healthpro"), token("cm", "community"), token("old", null)));
        ExpoPushServiceImpl push = new ExpoPushServiceImpl(tokens, http);
        ReflectionTestUtils.setField(push, "pushEnabled", true);

        push.sendToUserInApp(5L, "healthpro", "New appointment request", "Maya, today", Map.of("type", "HEALTH_APPOINTMENT_REQUEST"), "default");

        ArgumentCaptor<HttpEntity> sent = ArgumentCaptor.forClass(HttpEntity.class);
        verify(http, atLeastOnce()).exchange(anyString(), eq(HttpMethod.POST), sent.capture(), any(Class.class));
        String body = String.valueOf(sent.getAllValues().stream().map(HttpEntity::getBody).toList());
        assertThat(body).contains("ExponentPushToken[hp]", "ExponentPushToken[old]").doesNotContain("ExponentPushToken[cm]");
    }

    @Test
    @DisplayName("Nothing is sent when the person has no device for that app")
    void noDevice() {
        PushTokenRepository tokens = mock(PushTokenRepository.class);
        RestTemplate http = mock(RestTemplate.class);
        when(tokens.findByUserIdAndActiveTrue(5L)).thenReturn(List.of(token("cm", "community")));
        ExpoPushServiceImpl push = new ExpoPushServiceImpl(tokens, http);
        ReflectionTestUtils.setField(push, "pushEnabled", true);
        push.sendToUserInApp(5L, "field", "t", "b", Map.of("type", "HOME_SERVICE_JOB"), "default");
        verifyNoInteractions(http);
    }
}
