package com.manacommunity.api.events;

import com.manacommunity.api.events.entity.EventBookingRegistration;
import com.manacommunity.api.events.entity.EventCommunity;
import com.manacommunity.api.events.entity.EventPoojaSeva;
import com.manacommunity.api.events.entity.EventTicketCategory;
import com.manacommunity.api.events.repository.*;
import com.manacommunity.api.events.service.EventFeeResolver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class EventFeeAuthorityTest {

    private final PoojaSevaRepository sevas = mock(PoojaSevaRepository.class);
    private final EventCommunityRepository events = mock(EventCommunityRepository.class);
    private final EventTicketCategoryRepository tickets = mock(EventTicketCategoryRepository.class);
    private final EventFeeResolver fees = new EventFeeResolver(sevas, mock(LunchDinnerRepository.class),
            mock(CompetitionRepository.class), mock(CulturalEventRepository.class), events, tickets);

    @BeforeEach
    void setUp() {
        EventPoojaSeva seva = mock(EventPoojaSeva.class);
        when(seva.getFee()).thenReturn(new BigDecimal("501"));
        when(seva.getName()).thenReturn("Homam");
        when(sevas.findById(5L)).thenReturn(Optional.of(seva));
        EventPoojaSeva unpriced = mock(EventPoojaSeva.class);
        when(sevas.findById(6L)).thenReturn(Optional.of(unpriced));
        EventCommunity event = mock(EventCommunity.class);
        when(event.getId()).thenReturn(3L);
        when(event.getTitle()).thenReturn("Utsav");
        when(event.getPriceType()).thenReturn(EventCommunity.PriceType.PAID);
        when(event.getPrice()).thenReturn(200.0);
        when(events.findById(3L)).thenReturn(Optional.of(event));
        EventTicketCategory vip = new EventTicketCategory();
        vip.setName("VIP");
        vip.setPrice(900.0);
        vip.setIsActive(true);
        when(tickets.findByEventIdOrderByDisplayOrderAscIdAsc(3L)).thenReturn(List.of(vip));
    }

    @Test
    @DisplayName("the fee is the listed one, per person, by ticket category where one is chosen")
    void listedFees() {
        assertThat(EventFeeResolver.chargeFor(fees.quote("pooja-5"), 2, false))
                .isEqualTo(new EventFeeResolver.Charge(1002.0, "INITIATED"));
        assertThat(EventFeeResolver.chargeFor(fees.quote("event-3"), 1, true))
                .isEqualTo(new EventFeeResolver.Charge(200.0, "PENDING"));
        assertThat(EventFeeResolver.chargeFor(fees.quote("event-3", null, "vip"), 1, false).fee()).isEqualTo(900.0);
    }

    @Test
    @DisplayName("an activity with no price on record is left for the office, not treated as free")
    void unpricedIsNotFree() {
        for (String activity : new String[]{"pooja-6", "pooja-999", "made-up", null}) {
            assertThat(EventFeeResolver.chargeFor(fees.quote(activity), 1, false))
                    .isEqualTo(new EventFeeResolver.Charge(0.0, "PENDING"));
        }
    }
}
