package com.manacommunity.api.unit.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.controller.ProcurementHubController;
import com.manacommunity.api.model.*;
import com.manacommunity.api.repository.*;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@DisplayName("Reverse auction: awarding a supplier's bid sends them a purchase order")
class AuctionAwardPurchaseOrderTest {

    private final SupplierProfileRepository suppliers = mock(SupplierProfileRepository.class);
    private final ProcurementRFQRepository rfqs = mock(ProcurementRFQRepository.class);
    private final ProcurementPORepository pos = mock(ProcurementPORepository.class);
    private final AuctionBidRepository bids = mock(AuctionBidRepository.class);
    private final LoggedInUserService users = mock(LoggedInUserService.class);
    private final ProcurementHubController controller = new ProcurementHubController(
            suppliers, mock(SupplierProductRepository.class), rfqs, mock(SupplierQuoteRepository.class), pos,
            mock(BulkBuyCampaignRepository.class), mock(BulkBuyCommitmentRepository.class), bids,
            mock(PurchaseCalendarEntryRepository.class), mock(SupplierPerformanceEventRepository.class),
            new ObjectMapper(), users);

    private final UserPrincipal admin = mock(UserPrincipal.class);
    private ProcurementRFQ rfq;
    private AuctionBid bid;

    @BeforeEach
    void setUp() {
        AppUser adminUser = AppUser.builder().id(1L).community(Community.builder().id(10L).build()).build();
        when(users.resolve(admin)).thenReturn(adminUser);
        rfq = ProcurementRFQ.builder().id(3L).rfqNumber("RFQ-10-1").title("Cleaning").communityId(10L)
                .status(RFQStatus.OPEN).isReverseAuction(true).deliveryLocation("Block A store")
                .deliveryDeadline(LocalDate.now().plusDays(9)).items(new ArrayList<>()).build();
        rfq.getItems().add(RFQItem.builder().id(11L).rfq(rfq).productName("Phenyl").unit("litres").quantity(20).build());
        when(rfqs.findByIdAndCommunityId(3L, 10L)).thenReturn(Optional.of(rfq));
        bid = AuctionBid.builder().id(5L).rfqId(3L).supplierId(7L).supplierName("Clean Co")
                .bidAmount(BigDecimal.valueOf(4200)).deliveryDays(4).status(AuctionBidStatus.ACTIVE)
                .createdAt(LocalDateTime.now()).updatedAt(LocalDateTime.now()).build();
        when(bids.findById(5L)).thenReturn(Optional.of(bid));
        when(bids.findByRfqIdAndStatusOrderByBidAmountAsc(3L, AuctionBidStatus.ACTIVE)).thenReturn(List.of(bid));
        when(pos.save(any())).thenAnswer(i -> i.getArgument(0));
    }

    @Test
    @DisplayName("The winning supplier gets one order at the bid total, listing the requested items")
    void createsOrder() {
        when(suppliers.findById(7L)).thenReturn(Optional.of(SupplierProfile.builder().id(7L).businessName("Clean Co").build()));

        controller.awardAuctionBid(3L, 5L, admin);

        ArgumentCaptor<ProcurementPO> po = ArgumentCaptor.forClass(ProcurementPO.class);
        verify(pos).save(po.capture());
        assertThat(po.getValue().getSupplier().getId()).isEqualTo(7L);
        assertThat(po.getValue().getStatus()).isEqualTo(POStatus.SENT);
        assertThat(po.getValue().getGrandTotal()).isEqualByComparingTo("4200");
        assertThat(po.getValue().getItems()).singleElement()
                .satisfies(line -> assertThat(line.getTotalPrice()).isEqualByComparingTo("4200"));
        assertThat(po.getValue().getNotes()).contains("20 litres Phenyl");
        assertThat(po.getValue().getDeliveryDeadline()).isEqualTo(LocalDate.now().plusDays(4));
        assertThat(rfq.getStatus()).isEqualTo(RFQStatus.AWARDED);
    }

    @Test
    @DisplayName("An older bid that does not match a supplier record is awarded without an order")
    void legacyBidNoOrder() {
        when(suppliers.findById(7L)).thenReturn(Optional.of(SupplierProfile.builder().id(7L).businessName("Someone else").build()));

        controller.awardAuctionBid(3L, 5L, admin);

        verify(pos, never()).save(any());
        assertThat(bid.getStatus()).isEqualTo(AuctionBidStatus.AWARDED);
    }

    @Test
    @DisplayName("The winner, and suppliers who can quote on a newly opened request, are told in Partner")
    void suppliersNotified() {
        var push = mock(com.manacommunity.api.service.ExpoPushService.class);
        org.springframework.test.util.ReflectionTestUtils.setField(controller, "pushService", push);
        when(suppliers.findById(7L)).thenReturn(Optional.of(SupplierProfile.builder().id(7L).businessName("Clean Co").ownerUserId(70L).build()));

        controller.awardAuctionBid(3L, 5L, admin);
        verify(push).sendToUserInApp(eq(70L), eq("partner"), eq("You won the auction"), anyString(), anyMap(), eq("default"));

        ProcurementRFQ draft = ProcurementRFQ.builder().id(8L).title("Paint").communityId(10L).status(RFQStatus.DRAFT)
                .items(new ArrayList<>()).build();
        when(rfqs.findByIdAndCommunityId(8L, 10L)).thenReturn(Optional.of(draft));
        when(rfqs.save(any())).thenAnswer(i -> i.getArgument(0));
        when(suppliers.findByCommunityIdAndActiveTrueAndOwnerUserIdIsNotNull(10L)).thenReturn(List.of(
                SupplierProfile.builder().id(7L).ownerUserId(70L).build(),
                SupplierProfile.builder().id(9L).ownerUserId(90L).build()));

        controller.publishRFQ(8L, admin);
        verify(push).sendToUserInApp(eq(70L), eq("partner"), eq("New request for quotes"), anyString(), anyMap(), eq("default"));
        verify(push).sendToUserInApp(eq(90L), eq("partner"), eq("New request for quotes"), anyString(), anyMap(), eq("default"));
    }
}
