package com.manacommunity.api.unit.service;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.model.*;
import com.manacommunity.api.procurementhub.SupplierPortalService;
import com.manacommunity.api.procurementhub.SupplierPortalService.QuoteItemRequest;
import com.manacommunity.api.procurementhub.SupplierPortalService.QuoteRequest;
import com.manacommunity.api.repository.AuctionBidRepository;
import com.manacommunity.api.repository.ProcurementPORepository;
import com.manacommunity.api.repository.ProcurementRFQRepository;
import com.manacommunity.api.repository.SupplierProfileRepository;
import com.manacommunity.api.repository.SupplierQuoteRepository;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@DisplayName("Supplier portal: suppliers see, quote on and confirm only what is theirs")
class SupplierPortalServiceTest {

    private final SupplierProfileRepository suppliers = mock(SupplierProfileRepository.class);
    private final ProcurementRFQRepository rfqs = mock(ProcurementRFQRepository.class);
    private final SupplierQuoteRepository quotes = mock(SupplierQuoteRepository.class);
    private final ProcurementPORepository pos = mock(ProcurementPORepository.class);
    private final AuctionBidRepository bids = mock(AuctionBidRepository.class);
    private final SupplierPortalService service = new SupplierPortalService(suppliers, rfqs, quotes, pos, bids);

    private final AppUser supplierUser = AppUser.builder().id(50L).phone("+91 98765 43210").build();
    private SupplierProfile mine;
    private ProcurementRFQ rfq;

    @BeforeEach
    void setUp() {
        mine = SupplierProfile.builder().id(7L).businessName("Clean Co").mobile("9876543210")
                .communityId(1L).ownerUserId(50L).build();
        when(suppliers.findByOwnerUserIdAndActiveTrue(50L)).thenReturn(List.of(mine));
        when(suppliers.findUnclaimedByMobileEnding(anyString())).thenReturn(List.of());
        rfq = ProcurementRFQ.builder().id(3L).rfqNumber("RFQ-1").title("Cleaning supplies").communityId(1L)
                .status(RFQStatus.OPEN).quotationDeadline(LocalDate.now().plusDays(2))
                .approvedBudget(BigDecimal.valueOf(50000)).quotesReceived(0).items(new ArrayList<>()).build();
        rfq.getItems().add(RFQItem.builder().id(11L).rfq(rfq).productName("Phenyl").unit("litres").quantity(20).build());
        when(rfqs.findById(3L)).thenReturn(Optional.of(rfq));
        when(rfqs.findByStatusInAndQuotationDeadlineGreaterThanEqualOrderByCreatedAtDesc(any(), any())).thenReturn(List.of(rfq));
        when(quotes.findByRfqIdAndSupplierIdIn(anyLong(), any())).thenReturn(List.of());
        when(quotes.save(any())).thenAnswer(i -> i.getArgument(0));
    }

    private QuoteRequest quote(BigDecimal price) {
        return new QuoteRequest(List.of(new QuoteItemRequest(11L, null, price, BigDecimal.valueOf(18), 2, null)),
                BigDecimal.valueOf(100), LocalDate.now().plusDays(10).toString(), LocalDate.now().plusDays(5).toString(),
                "30 days", null);
    }

    @Test
    @DisplayName("A supplier the society added is linked to the account with the same mobile number")
    void claimsByMobile() {
        when(suppliers.findByOwnerUserIdAndActiveTrue(51L)).thenReturn(List.of());
        SupplierProfile unclaimed = SupplierProfile.builder().id(8L).mobile("098765 43210").communityId(1L).build();
        SupplierProfile other = SupplierProfile.builder().id(9L).mobile("98765432100").communityId(1L).build();
        when(suppliers.findUnclaimedByMobileEnding("9876543210")).thenReturn(List.of(unclaimed, other));
        when(suppliers.save(any())).thenAnswer(i -> i.getArgument(0));

        List<SupplierProfile> linked = service.myProfiles(AppUser.builder().id(51L).phone("9876543210").build());

        assertThat(linked).extracting(SupplierProfile::getId).containsExactly(8L);
        assertThat(unclaimed.getOwnerUserId()).isEqualTo(51L);
    }

    @Test
    @DisplayName("Someone who is not a supplier is refused")
    void nonSupplierRefused() {
        AppUser resident = AppUser.builder().id(60L).phone("9000000000").build();
        when(suppliers.findByOwnerUserIdAndActiveTrue(60L)).thenReturn(List.of());
        assertThatThrownBy(() -> service.openRfqs(resident)).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("A supplier sees open RFQs in their society, without the society's budget")
    void seesOwnSocietysRfqs() {
        var list = service.openRfqs(supplierUser);
        assertThat(list).hasSize(1);
        assertThat(list.get(0).items()).extracting(SupplierPortalService.SupplierRfqView.Item::productName).containsExactly("Phenyl");
        assertThat(SupplierPortalService.SupplierRfqView.class.getRecordComponents())
                .extracting(c -> c.getName()).doesNotContain("approvedBudget", "estimatedValue", "invitedSupplierIds");
    }

    @Test
    @DisplayName("Another society's RFQ, or one inviting other suppliers, is not visible")
    void otherRfqsHidden() {
        rfq.setCommunityId(2L);
        assertThat(service.openRfqs(supplierUser)).isEmpty();
        assertThatThrownBy(() -> service.rfq(supplierUser, 3L)).isInstanceOf(ResourceNotFoundException.class);

        rfq.setCommunityId(1L);
        rfq.setInvitedSupplierIds("12,13");
        assertThat(service.openRfqs(supplierUser)).isEmpty();
        rfq.setInvitedSupplierIds("12, 7");
        assertThat(service.openRfqs(supplierUser)).hasSize(1);
    }

    @Test
    @DisplayName("A quote is priced as the signed-in supplier, and only once per RFQ")
    void quotesAsSelf() {
        var view = service.submitQuote(supplierUser, 3L, quote(BigDecimal.valueOf(50)));

        // 20 litres x 50 = 1000, GST 18% = 180, delivery 100.
        assertThat(view.grandTotal()).isEqualByComparingTo("1280");
        verify(quotes).save(argThat(q -> q.getSupplier() == mine));
        assertThat(rfq.getStatus()).isEqualTo(RFQStatus.QUOTES_RECEIVED);

        when(quotes.findByRfqIdAndSupplierIdIn(anyLong(), any())).thenReturn(List.of(
                SupplierQuote.builder().id(1L).rfq(rfq).supplier(mine).status(QuoteStatus.SUBMITTED).build()));
        assertThatThrownBy(() -> service.submitQuote(supplierUser, 3L, quote(BigDecimal.TEN)))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("No quotes after the deadline, on items not asked for, or with a negative price")
    void quoteRules() {
        assertThatThrownBy(() -> service.submitQuote(supplierUser, 3L, quote(BigDecimal.valueOf(-1))))
                .isInstanceOf(IllegalArgumentException.class);
        QuoteRequest wrongItem = new QuoteRequest(List.of(new QuoteItemRequest(99L, 1, BigDecimal.ONE, null, null, null)),
                null, LocalDate.now().plusDays(3).toString(), LocalDate.now().plusDays(3).toString(), null, null);
        assertThatThrownBy(() -> service.submitQuote(supplierUser, 3L, wrongItem)).isInstanceOf(IllegalArgumentException.class);

        rfq.setQuotationDeadline(LocalDate.now().minusDays(1));
        assertThatThrownBy(() -> service.submitQuote(supplierUser, 3L, quote(BigDecimal.ONE))).isInstanceOf(IllegalStateException.class);
        verify(quotes, never()).save(any());
    }

    @Test
    @DisplayName("A supplier confirms only their own sent purchase orders")
    void acknowledgeOwnPo() {
        ProcurementPO po = ProcurementPO.builder().id(4L).poNumber("PO-1").supplier(mine)
                .status(POStatus.SENT).items(new ArrayList<>()).build();
        SupplierProfile someoneElse = SupplierProfile.builder().id(99L).build();
        ProcurementPO theirs = ProcurementPO.builder().id(5L).supplier(someoneElse)
                .status(POStatus.SENT).items(new ArrayList<>()).build();
        when(pos.findById(4L)).thenReturn(Optional.of(po));
        when(pos.findById(5L)).thenReturn(Optional.of(theirs));
        when(pos.save(any())).thenAnswer(i -> i.getArgument(0));

        assertThat(service.acknowledge(supplierUser, 4L).status()).isEqualTo("ACKNOWLEDGED");
        assertThatThrownBy(() -> service.acknowledge(supplierUser, 5L)).isInstanceOf(ResourceNotFoundException.class);
        assertThat(theirs.getStatus()).isEqualTo(POStatus.SENT);
    }

    private void makeAuction() {
        rfq.setIsReverseAuction(true);
        rfq.setAuctionDeadline(java.time.LocalDateTime.now().plusHours(2));
        rfq.setReservePrice(BigDecimal.valueOf(5000));
        when(rfqs.findByIsReverseAuctionTrueAndStatusInOrderByCreatedAtDesc(any())).thenReturn(List.of(rfq));
        when(bids.save(any())).thenAnswer(i -> i.getArgument(0));
    }

    @Test
    @DisplayName("A supplier bids as their supplier record, replacing their earlier bid, and sees their rank")
    void bidsAsSelf() {
        makeAuction();
        AuctionBid earlier = AuctionBid.builder().id(1L).rfqId(3L).supplierId(7L).bidAmount(BigDecimal.valueOf(4800))
                .status(AuctionBidStatus.ACTIVE).build();
        AuctionBid rival = AuctionBid.builder().id(2L).rfqId(3L).supplierId(99L).bidAmount(BigDecimal.valueOf(4000))
                .status(AuctionBidStatus.ACTIVE).build();
        AuctionBid mineNow = AuctionBid.builder().id(3L).rfqId(3L).supplierId(7L).bidAmount(BigDecimal.valueOf(4500))
                .status(AuctionBidStatus.ACTIVE).build();
        when(bids.findByRfqIdAndSupplierId(3L, 7L)).thenReturn(List.of(earlier));
        when(bids.findByRfqIdAndStatusOrderByBidAmountAsc(3L, AuctionBidStatus.ACTIVE)).thenReturn(List.of(rival, mineNow));

        var view = service.placeBid(supplierUser, 3L, new SupplierPortalService.BidRequest(BigDecimal.valueOf(4500), 3, null));

        assertThat(earlier.getStatus()).isEqualTo(AuctionBidStatus.WITHDRAWN);
        verify(bids).save(argThat(b -> b.getStatus() == AuctionBidStatus.ACTIVE && b.getSupplierId() == 7L
                && "Clean Co".equals(b.getSupplierName())));
        assertThat(view.myRank()).isEqualTo(2);
        assertThat(view.lowestBid()).isEqualByComparingTo("4000");
        assertThat(view.bidCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("Bids above the society's maximum, at zero, or after the auction closes are refused")
    void bidRules() {
        makeAuction();
        assertThatThrownBy(() -> service.placeBid(supplierUser, 3L, new SupplierPortalService.BidRequest(BigDecimal.valueOf(6000), null, null)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.placeBid(supplierUser, 3L, new SupplierPortalService.BidRequest(BigDecimal.ZERO, null, null)))
                .isInstanceOf(IllegalArgumentException.class);
        rfq.setAuctionDeadline(java.time.LocalDateTime.now().minusMinutes(1));
        assertThatThrownBy(() -> service.placeBid(supplierUser, 3L, new SupplierPortalService.BidRequest(BigDecimal.TEN, null, null)))
                .isInstanceOf(IllegalStateException.class);
        assertThat(service.openAuctions(supplierUser)).isEmpty();
        verify(bids, never()).save(any());
    }

    @Test
    @DisplayName("Auctions the supplier is not part of are not listed")
    void otherAuctionsHidden() {
        makeAuction();
        assertThat(service.openAuctions(supplierUser)).hasSize(1);
        rfq.setCommunityId(2L);
        assertThat(service.openAuctions(supplierUser)).isEmpty();
    }
}
