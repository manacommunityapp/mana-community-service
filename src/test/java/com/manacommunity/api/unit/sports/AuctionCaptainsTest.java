package com.manacommunity.api.unit.sports;

import com.manacommunity.api.sports.model.SportsAuctionTeam;
import com.manacommunity.api.sports.model.SportsEventRegistration;
import com.manacommunity.api.sports.util.AuctionCaptains;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class AuctionCaptainsTest {

    private static AppUser user(Long id, String fullName) {
        AppUser user = new AppUser();
        user.setId(id);
        user.setFullName(fullName);
        return user;
    }

    @Test
    void collectsTheOwnerAndTheCaptainOfEveryTeam() {
        SportsAuctionTeam a = SportsAuctionTeam.builder().ownerUser(user(1L, "A")).captainUser(user(1L, "A")).build();
        SportsAuctionTeam b = SportsAuctionTeam.builder().ownerUser(user(2L, "B")).captainUser(user(3L, "C")).build();
        SportsAuctionTeam noOne = SportsAuctionTeam.builder().build();

        assertThat(AuctionCaptains.captainUserIds(List.of(a, b, noOne))).containsExactlyInAnyOrder(1L, 2L, 3L);
    }

    @Test
    void aPlayerWhoRegisteredAsCaptainIsNotAuctioned() {
        assertThat(AuctionCaptains.isCaptainRole("Captain")).isTrue();
        assertThat(AuctionCaptains.isCaptainRole(" captain ")).isTrue();
        assertThat(AuctionCaptains.isCaptainRole("Vice Captain")).isFalse();
        assertThat(AuctionCaptains.isCaptainRole("Standard Player")).isFalse();
        assertThat(AuctionCaptains.isCaptainRole(null)).isFalse();
    }

    @Test
    void theCaptainsOwnEntryIsLeftOut() {
        assertThat(AuctionCaptains.isCaptainEntry(user(7L, "Chethan Kumar"), "Chethan Kumar", Set.of(7L))).isTrue();
        assertThat(AuctionCaptains.isCaptainEntry(user(7L, "Chethan  Kumar"), " chethan kumar ", Set.of(7L))).isTrue();
    }

    @Test
    void aFamilyMemberRegisteredUnderTheCaptainStaysInThePool() {
        assertThat(AuctionCaptains.isCaptainEntry(user(7L, "Chethan Kumar"), "Aarav Kumar", Set.of(7L))).isFalse();
    }

    @Test
    void otherPlayersAndPlayersWithoutAnAccountStayInThePool() {
        assertThat(AuctionCaptains.isCaptainEntry(user(8L, "Ravi Rao"), "Ravi Rao", Set.of(7L))).isFalse();
        assertThat(AuctionCaptains.isCaptainEntry(null, "Walk-in Player", Set.of(7L))).isFalse();
        assertThat(AuctionCaptains.isCaptainEntry(user(7L, null), "Chethan Kumar", Set.of(7L))).isFalse();
    }

    @Test
    void familyMemberCaptainInUnder18IsExcludedViaTeamOwnerNameWhileSiblingStaysInPool() {
        AppUser parent = user(7L, "Chethan Kumar");
        SportsAuctionTeam u18Team = SportsAuctionTeam.builder()
                .ownerUser(parent)
                .captainUser(parent)
                .ownerName("Aarav Kumar")
                .build();

        assertThat(AuctionCaptains.isCaptainEntry(parent, "Aarav Kumar", List.of(u18Team))).isTrue();
        assertThat(AuctionCaptains.isCaptainEntry(parent, "Diya Kumar", List.of(u18Team))).isFalse();
    }

    @Test
    void confirmedCaptainRegistrationKeyExcludesUnder18CaptainEvenAcrossSiblings() {
        AppUser parent = user(7L, "Chethan Kumar");
        SportsEventRegistration captainReg = SportsEventRegistration.builder()
                .user(parent)
                .playerName("Aarav Kumar")
                .captainNomination(true)
                .captainConfirmation(true)
                .build();
        SportsEventRegistration siblingReg = SportsEventRegistration.builder()
                .user(parent)
                .playerName("Diya Kumar")
                .captainNomination(false)
                .captainConfirmation(false)
                .build();

        Set<String> keys = AuctionCaptains.captainRegistrationKeys(List.of(captainReg, siblingReg));

        assertThat(AuctionCaptains.isCaptainEntry(parent, "Aarav Kumar", List.of(), keys)).isTrue();
        assertThat(AuctionCaptains.isCaptainEntry(parent, "Diya Kumar", List.of(), keys)).isFalse();
        assertThat(AuctionCaptains.isCaptainRegistration(captainReg)).isTrue();
        assertThat(AuctionCaptains.isCaptainRegistration(siblingReg)).isFalse();
    }
}
