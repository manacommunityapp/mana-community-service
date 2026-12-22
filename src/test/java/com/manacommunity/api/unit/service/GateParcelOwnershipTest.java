package com.manacommunity.api.unit.service;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.parcel.controller.ParcelController.ParcelView;
import com.manacommunity.api.parcel.entity.ParcelRecord;
import com.manacommunity.api.parcel.repository.ParcelRecordRepository;
import com.manacommunity.api.parcel.service.ParcelService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@DisplayName("Gate parcels: a resident sees and unlocks only their own parcels")
class GateParcelOwnershipTest {

    private final ParcelRecordRepository repo = mock(ParcelRecordRepository.class);
    private final ParcelService service = new ParcelService(repo);

    private ParcelRecord parcel(long id, String flat, Long residentUserId) {
        ParcelRecord p = ParcelRecord.builder().id(id).communityId(1L).flatNo(flat)
                .residentUserId(residentUserId).status("AWAITING_PICKUP").build();
        when(repo.findById(id)).thenReturn(Optional.of(p));
        when(repo.save(any())).thenAnswer(i -> i.getArgument(0));
        return p;
    }

    @Test
    @DisplayName("The resident of the flat gets the pickup OTP")
    void ownFlatGetsOtp() {
        parcel(5L, "A-101", null);
        assertThat(service.generateCollectionOtp(5L, 1L, 200L, "a-101 ").getCollectionOtp()).hasSize(6);
    }

    @Test
    @DisplayName("A neighbour cannot get the OTP for someone else's parcel")
    void neighbourRefused() {
        parcel(5L, "A-101", null);
        parcel(6L, "A-102", 300L);
        assertThatThrownBy(() -> service.generateCollectionOtp(5L, 1L, 200L, "B-202"))
                .isInstanceOf(ResourceNotFoundException.class);
        // Addressed to a named person: someone else in the same flat is refused too.
        assertThatThrownBy(() -> service.generateCollectionOtp(6L, 1L, 200L, "A-102"))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(repo, never()).save(any());
    }

    @Test
    @DisplayName("Staff (null resident) can issue an OTP for any parcel in the society")
    void staffAllowed() {
        parcel(5L, "A-101", 300L);
        assertThat(service.generateCollectionOtp(5L, 1L).getCollectionOtp()).hasSize(6);
    }

    @Test
    @DisplayName("A resident's list holds only their flat's parcels, and nothing without a flat")
    void residentListScoped() {
        ParcelRecord mine = ParcelRecord.builder().id(1L).communityId(1L).flatNo("A-101").build();
        ParcelRecord flatmates = ParcelRecord.builder().id(2L).communityId(1L).flatNo("A-101").residentUserId(300L).build();
        when(repo.findByCommunityIdAndFlatNoAndStatusOrderByCreatedAtDesc(1L, "A-101", "AWAITING_PICKUP"))
                .thenReturn(List.of(mine, flatmates));
        assertThat(service.getResidentParcels(1L, 200L, "A-101")).containsExactly(mine);
        assertThat(service.getResidentParcels(1L, 200L, " ")).isEmpty();
    }

    @Test
    @DisplayName("Only the resident sees the pickup code; staff see that one was issued")
    void codeOnlyForResident() {
        ParcelRecord p = ParcelRecord.builder().id(1L).flatNo("A-101").status("AWAITING_PICKUP").collectionOtp("123456").build();
        assertThat(ParcelView.forResident(p).collectionOtp()).isEqualTo("123456");
        assertThat(ParcelView.forStaff(p).collectionOtp()).isNull();
        assertThat(ParcelView.forStaff(p).otpIssued()).isTrue();

        p.setStatus("COLLECTED");
        assertThat(ParcelView.forResident(p).collectionOtp()).isNull();
        assertThat(ParcelView.forStaff(p).otpIssued()).isFalse();
    }
}
