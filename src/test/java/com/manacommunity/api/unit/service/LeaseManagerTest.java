package com.manacommunity.api.unit.service;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.tenancy.controller.LeaseManagerController;
import com.manacommunity.api.tenancy.entity.TenantDocument;
import com.manacommunity.api.tenancy.entity.TenantRecord;
import com.manacommunity.api.tenancy.repository.TenantDocumentRepository;
import com.manacommunity.api.tenancy.repository.TenantRecordRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@DisplayName("Property OS lease manager")
class LeaseManagerTest {

    private final TenantRecordRepository tenants = mock(TenantRecordRepository.class);
    private final TenantDocumentRepository documents = mock(TenantDocumentRepository.class);
    private final LeaseManagerController controller = new LeaseManagerController(tenants, documents);
    private final LocalDate today = LocalDate.now(ZoneId.of("Asia/Kolkata"));

    private static UserPrincipal admin(long community) {
        UserPrincipal p = mock(UserPrincipal.class);
        when(p.getCommunityId()).thenReturn(community);
        return p;
    }

    private TenantRecord tenant(long id, long community, LocalDate end, TenantRecord.TenantStatus status) {
        TenantRecord t = TenantRecord.builder().id(id).communityId(community).flatNumber("101").towerName("A")
                .tenantName("Ravi").leaseStartDate(today.minusMonths(10)).leaseEndDate(end).status(status).build();
        when(tenants.findById(id)).thenReturn(Optional.of(t));
        return t;
    }

    @Test
    @DisplayName("Lists current tenants of the society, soonest expiry first, with renewal due inside 30 days")
    void list() {
        TenantRecord due = tenant(1, 5, today.plusDays(10), TenantRecord.TenantStatus.ACTIVE);
        TenantRecord later = tenant(2, 5, today.plusDays(200), TenantRecord.TenantStatus.ACTIVE);
        TenantRecord gone = tenant(3, 5, today.minusDays(3), TenantRecord.TenantStatus.MOVED_OUT);
        TenantRecord other = tenant(4, 9, today.plusDays(1), TenantRecord.TenantStatus.ACTIVE);
        when(tenants.findAll()).thenReturn(List.of(later, due, gone, other));
        when(documents.findByTenantRecordIdAndDocumentType(1L, TenantDocument.DocumentType.POLICE_VERIFICATION))
                .thenReturn(List.of(TenantDocument.builder().verificationStatus(TenantDocument.VerificationStatus.APPROVED).build()));

        var leases = controller.list(admin(5));
        assertThat(leases).extracting(LeaseManagerController.Lease::id).containsExactly(1L, 2L);
        assertThat(leases.get(0).renewalStatus()).isEqualTo("RENEWAL_DUE");
        assertThat(leases.get(0).policeVerification()).isTrue();
        assertThat(leases.get(0).unitNumber()).isEqualTo("A-101");
        assertThat(leases.get(1).renewalStatus()).isEqualTo("ACTIVE");
    }

    @Test
    @DisplayName("Renewal extends from the end date, or from today once expired; other societies are refused")
    void renew() {
        when(tenants.save(any())).thenAnswer(i -> i.getArgument(0));
        TenantRecord t = tenant(1, 5, today.plusDays(10), TenantRecord.TenantStatus.ACTIVE);
        controller.renew(1L, new LeaseManagerController.Renewal(11, new BigDecimal("25000")), admin(5));
        assertThat(t.getLeaseEndDate()).isEqualTo(today.plusDays(10).plusMonths(11));
        assertThat(t.getMonthlyRent()).isEqualByComparingTo("25000");

        TenantRecord expired = tenant(2, 5, today.minusDays(40), TenantRecord.TenantStatus.ACTIVE);
        var lease = controller.renew(2L, new LeaseManagerController.Renewal(12, null), admin(5));
        assertThat(expired.getLeaseEndDate()).isEqualTo(today.plusMonths(12));
        assertThat(lease.renewalStatus()).isEqualTo("ACTIVE");

        assertThatThrownBy(() -> controller.renew(1L, new LeaseManagerController.Renewal(11, null), admin(9)))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> controller.update(1L, new LeaseManagerController.LeaseUpdate(null, null, today, today.minusDays(1)), admin(5)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
