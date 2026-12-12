package com.manacommunity.api.unit.sports;

import com.manacommunity.api.sports.util.AuctionPlayerFlat;
import com.manacommunity.api.user.model.AppUser;
import org.hibernate.LazyInitializationException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AuctionPlayerFlatTest {

    private static AppUser user(String block, String flat) {
        AppUser user = new AppUser();
        user.setBlock(block);
        user.setFlatNo(flat);
        return user;
    }

    @Test
    void combinesBlockAndFlat() {
        assertThat(AuctionPlayerFlat.labelFor(user("B", "1008"))).isEqualTo("Block B, Flat 1008");
    }

    @Test
    void keepsAnAlreadyFormattedFlat() {
        assertThat(AuctionPlayerFlat.labelFor(user(null, "Block B, Flat 1008"))).isEqualTo("Block B, Flat 1008");
    }

    @Test
    void hasNoFlatForPlayersWithoutAnAccountOrAddress() {
        assertThat(AuctionPlayerFlat.labelFor(null)).isNull();
        assertThat(AuctionPlayerFlat.labelFor(user(null, null))).isNull();
        assertThat(AuctionPlayerFlat.labelFor(user("  ", ""))).isNull();
    }

    @Test
    void leavesTheFlatOutRatherThanFailingWhenTheSessionIsClosed() {
        AppUser closed = mock(AppUser.class);
        when(closed.getFlatNo()).thenThrow(new LazyInitializationException("no session"));

        assertThat(AuctionPlayerFlat.labelFor(closed)).isNull();
    }
}
