package com.manacommunity.api.visitor.service;

import com.manacommunity.api.telephony.exotel.service.ExotelClient;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.visitor.entity.VisitorAuditLog;
import com.manacommunity.api.visitor.entity.VisitorPass;
import com.manacommunity.api.visitor.repository.VisitorAuditLogRepository;
import com.manacommunity.api.visitor.repository.VisitorPassRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class VisitorCallServiceTest {

    @Mock VisitorPassRepository passes;
    @Mock VisitorAuditLogRepository audit;
    @Mock ExotelClient exotel;
    @InjectMocks VisitorCallService service;

    private VisitorPass waiting() {
        AppUser resident = mock(AppUser.class);
        when(resident.getPhone()).thenReturn("9000000001");
        VisitorPass pass = mock(VisitorPass.class);
        when(pass.getId()).thenReturn(4L);
        when(pass.getResident()).thenReturn(resident);
        when(passes.findByStatusAndGuardInIsNotNullAndCreatedAtBetween(any(), any(), any())).thenReturn(List.of(pass));
        return pass;
    }

    @Test
    @DisplayName("an unanswered visitor request rings the resident once")
    void ringsUnanswered() {
        waiting();
        when(audit.findByVisitorPassIdOrderByTimestampDesc(4L)).thenReturn(List.of());
        when(exotel.ivrCall("9000000001", "visitor:4"))
                .thenReturn(new ExotelClient.CallResult(true, "sid", "QUEUED", null));

        service.sweep(LocalDateTime.now());

        verify(audit).save(any(VisitorAuditLog.class));
    }

    @Test
    @DisplayName("a request that has already been called is not rung again by the sweep")
    void doesNotRepeat() {
        VisitorPass pass = mock(VisitorPass.class);
        when(pass.getId()).thenReturn(4L);
        when(passes.findByStatusAndGuardInIsNotNullAndCreatedAtBetween(any(), any(), any())).thenReturn(List.of(pass));
        when(audit.findByVisitorPassIdOrderByTimestampDesc(4L))
                .thenReturn(List.of(VisitorAuditLog.builder().action(VisitorCallService.CALL_FAILED).build()));

        service.sweep(LocalDateTime.now());

        verify(exotel, never()).ivrCall(anyString(), anyString());
    }
}
