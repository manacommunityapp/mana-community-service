package com.manacommunity.api.unit.service;

import com.manacommunity.api.communityops.parcel.ParcelLogResponse;
import com.manacommunity.api.communityops.parcel.ParcelReceiveRequest;
import com.manacommunity.api.communityops.parcel.ParcelService;
import com.manacommunity.api.notification.orchestrator.UnifiedNotificationService;
import com.manacommunity.api.parcel.entity.ParcelRecord;
import com.manacommunity.api.parcel.repository.ParcelRecordRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.access.AccessDeniedException;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@DisplayName("One parcel system: the office desk logs and hands over the same parcels as the gate")
class OfficeParcelDeskTest {

    private final ParcelRecordRepository repo = mock(ParcelRecordRepository.class);
    private final UnifiedNotificationService notifications = mock(UnifiedNotificationService.class);
    private final ParcelService desk;

    @SuppressWarnings("unchecked")
    OfficeParcelDeskTest() {
        ObjectProvider<UnifiedNotificationService> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(notifications);
        desk = new ParcelService(repo, provider);
        when(repo.save(any())).thenAnswer(i -> {
            ParcelRecord p = i.getArgument(0);
            if (p.getId() == null) p.setId(11L);
            return p;
        });
    }

    @Test
    @DisplayName("A parcel logged at the desk lands in the gate's list with a code, and the resident is told")
    void receive() {
        ParcelRecord saved = desk.receive(1L, 900L, new ParcelReceiveRequest(" A-101 ", 200L, "Mom", "DTDC", "T9", "Box", null));

        ArgumentCaptor<ParcelRecord> p = ArgumentCaptor.forClass(ParcelRecord.class);
        verify(repo).save(p.capture());
        assertThat(p.getValue().getFlatNo()).isEqualTo("A-101");
        assertThat(p.getValue().getStatus()).isEqualTo("AWAITING_PICKUP");
        assertThat(p.getValue().getCollectionOtp()).hasSize(6);
        assertThat(p.getValue().getSenderName()).isEqualTo("Mom");
        verify(notifications).orchestrate(any());

        ParcelLogResponse view = ParcelLogResponse.from(saved);
        assertThat(view.status()).isEqualTo("NOTIFIED");
        assertThat(view.flatNumber()).isEqualTo("A-101");
    }

    @Test
    @DisplayName("Pickup needs the right code; a resident can confirm only their own parcel")
    void acknowledge() {
        ParcelRecord parcel = ParcelRecord.builder().id(5L).communityId(1L).flatNo("A-101").residentUserId(200L)
                .status("AWAITING_PICKUP").collectionOtp("482913").build();
        when(repo.findById(5L)).thenReturn(Optional.of(parcel));

        assertThatThrownBy(() -> desk.acknowledge(5L, 300L, "482913", 1L, false, "A-101"))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> desk.acknowledge(5L, 900L, "000000", 1L, true, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> desk.acknowledge(5L, 900L, "482913", 2L, true, null))
                .isInstanceOf(AccessDeniedException.class);

        desk.acknowledge(5L, 900L, "482913", 1L, true, null);
        assertThat(parcel.getStatus()).isEqualTo("COLLECTED");
        assertThat(parcel.getCollectedByUserId()).isEqualTo(900L);
        assertThat(ParcelLogResponse.from(parcel).status()).isEqualTo("PICKED_UP");
        assertThatThrownBy(() -> desk.acknowledge(5L, 900L, "482913", 1L, true, null))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("My parcels holds the resident's own, whether logged at the gate or the desk")
    void myParcels() {
        ParcelRecord gateLogged = ParcelRecord.builder().id(1L).flatNo("A-101").status("AWAITING_PICKUP").build();
        ParcelRecord someoneElses = ParcelRecord.builder().id(2L).flatNo("A-101").residentUserId(300L).status("AWAITING_PICKUP").build();
        when(repo.findByCommunityIdAndFlatNoAndStatusOrderByCreatedAtDesc(1L, "A-101", "AWAITING_PICKUP"))
                .thenReturn(List.of(gateLogged, someoneElses));
        assertThat(desk.getMyParcels(1L, 200L, "A-101")).containsExactly(gateLogged);
        assertThat(desk.getMyParcels(1L, 200L, null)).isEmpty();
    }

    @Test
    @DisplayName("The office view never carries the pickup code")
    void noCodeInView() {
        assertThat(ParcelLogResponse.class.getRecordComponents())
                .extracting(c -> c.getName()).doesNotContain("collectionOtp", "pickupOtp", "otp");
    }
}
