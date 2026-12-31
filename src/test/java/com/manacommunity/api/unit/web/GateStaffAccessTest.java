package com.manacommunity.api.unit.web;

import com.manacommunity.api.access.controller.AccessCardController;
import com.manacommunity.api.access.service.AccessCardService;
import com.manacommunity.api.communityops.parcel.ParcelService;
import com.manacommunity.api.parcel.entity.ParcelRecord;
import com.manacommunity.api.parcel.repository.ParcelRecordRepository;
import com.manacommunity.api.rbac.service.ErpTenantGuard;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@DisplayName("Guards work with the whole society's cards and parcels, residents only with their own")
class GateStaffAccessTest {

    private static UserPrincipal person(Long id, String role) {
        return new UserPrincipal(id, "p@example.test", "x", List.of(new SimpleGrantedAuthority("ROLE_" + role)), null, 1L);
    }

    @Test
    void guardSeesEveryCardAndResidentOnlyTheirOwn() {
        AccessCardService cards = mock(AccessCardService.class);
        AccessCardController controller = new AccessCardController(cards, mock(LoggedInUserService.class));

        controller.getCards(person(8L, "SECURITY_GUARD"), null, null);
        verify(cards).getCards(1L, null);

        controller.getCards(person(5L, "MEMBER"), null, 9L);
        verify(cards).getCards(1L, 5L);
    }

    @Test
    @SuppressWarnings("unchecked")
    void guardHandsOverAParcelButANeighbourCannot() {
        ParcelRecordRepository repo = mock(ParcelRecordRepository.class);
        ParcelRecord parcel = new ParcelRecord();
        parcel.setId(3L);
        parcel.setCommunityId(1L);
        parcel.setFlatNo("A-101");
        parcel.setResidentUserId(200L);
        parcel.setStatus("AWAITING_PICKUP");
        parcel.setCollectionOtp("123456");
        when(repo.findById(3L)).thenReturn(Optional.of(parcel));
        when(repo.save(any())).thenAnswer(i -> i.getArgument(0));
        LoggedInUserService users = mock(LoggedInUserService.class);
        AppUser neighbour = new AppUser();
        neighbour.setId(5L);
        neighbour.setFlatNo("B-202");
        when(users.resolve(any())).thenReturn(neighbour);
        var controller = new com.manacommunity.api.communityops.parcel.ParcelController(
                new ParcelService(repo, mock(ObjectProvider.class)), users);

        assertThatThrownBy(() -> handOver(controller, person(5L, "MEMBER"), "123456")).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> handOver(controller, person(8L, "SECURITY_GUARD"), "000000")).isInstanceOf(IllegalArgumentException.class);
        handOver(controller, person(8L, "SECURITY_GUARD"), "123456");
        assertThat(parcel.getStatus()).isEqualTo("COLLECTED");
    }

    private static void handOver(com.manacommunity.api.communityops.parcel.ParcelController desk, UserPrincipal who, String code) {
        desk.acknowledge(3L, new com.manacommunity.api.communityops.parcel.ParcelController.AcknowledgeRequest(code), who);
    }

    @Test
    void guardsAreNotOfficeStaff() {
        for (String role : List.of("SECURITY_GUARD", "SECURITY_STAFF")) {
            assertThat(ErpTenantGuard.isGateStaff(person(8L, role))).isTrue();
            assertThat(ErpTenantGuard.isCommunityStaff(person(8L, role))).isFalse();
        }
        assertThat(ErpTenantGuard.isGateStaff(person(5L, "MEMBER"))).isFalse();
        assertThat(ErpTenantGuard.isGateStaff(null)).isFalse();
    }
}
