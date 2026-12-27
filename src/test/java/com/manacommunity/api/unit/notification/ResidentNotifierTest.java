package com.manacommunity.api.unit.notification;

import com.manacommunity.api.notification.orchestrator.NotificationDtos.UnifiedNotificationRequest;
import com.manacommunity.api.notification.orchestrator.UnifiedNotificationService;
import com.manacommunity.api.notification.resident.ResidentNoticeRequested;
import com.manacommunity.api.notification.resident.ResidentNotifier;
import com.manacommunity.api.service.NotificationManagementService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class ResidentNotifierTest {

    private final UnifiedNotificationService orchestrator = mock(UnifiedNotificationService.class);
    private final ResidentNotifier notifier = new ResidentNotifier(mock(NotificationManagementService.class), orchestrator);

    @Test
    void thePushCarriesTheAddressToOpen() {
        assertThat(sent("/my-access").getData()).isEqualTo(Map.of("actionUrl", "/my-access"));
    }

    @Test
    void aNoticeWithoutAnAddressIsStillPushed() {
        assertThat(sent(null).getData()).isNull();
    }

    private UnifiedNotificationRequest sent(String url) {
        assertThat(notifier.notify(new ResidentNoticeRequested(7L, 1L, "Title", "Body", url))).isTrue();
        ArgumentCaptor<UnifiedNotificationRequest> request = ArgumentCaptor.forClass(UnifiedNotificationRequest.class);
        verify(orchestrator).orchestrate(request.capture());
        return request.getValue();
    }
}
