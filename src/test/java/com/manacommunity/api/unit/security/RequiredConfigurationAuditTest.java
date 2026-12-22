package com.manacommunity.api.unit.security;

import com.manacommunity.api.model.AuditLog;
import com.manacommunity.api.repository.AuditLogRepository;
import com.manacommunity.api.security.AuditAction;
import com.manacommunity.api.security.AuditModule;
import com.manacommunity.api.security.AuditService;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RequiredConfigurationAuditTest {
    @Test
    void requiredAdminAuditPropagatesPersistenceFailure() {
        AuditLogRepository repository = mock(AuditLogRepository.class);
        when(repository.save(any(AuditLog.class))).thenThrow(new IllegalStateException("audit storage unavailable"));

        AuditService service = new AuditService(repository);

        assertThatThrownBy(() -> service.recordRequired(AuditAction.CONFIG_UPDATED, AuditModule.ADMIN,
                "CommunityModule", "10", "SPORTS=false", "SPORTS=true"))
                .isInstanceOf(IllegalStateException.class);
    }
}
