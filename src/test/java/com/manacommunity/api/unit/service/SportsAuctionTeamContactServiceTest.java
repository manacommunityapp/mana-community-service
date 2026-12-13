package com.manacommunity.api.unit.service;

import com.manacommunity.api.security.AuditService;
import com.manacommunity.api.sports.dto.SportsAuctionTeamContactResponse;
import com.manacommunity.api.sports.model.*;
import com.manacommunity.api.sports.repository.SportsAuctionTeamRepository;
import com.manacommunity.api.sports.repository.SportsEventRegistrationRepository;
import com.manacommunity.api.sports.service.SportsAuctionTeamContactService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.model.FamilyMember;
import com.manacommunity.api.user.repository.FamilyMemberRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("SportsAuctionTeamContactService")
class SportsAuctionTeamContactServiceTest {

    @Mock private SportsAuctionTeamRepository teamRepo;
    @Mock private SportsEventRegistrationRepository registrationRepo;
    @Mock private FamilyMemberRepository familyMemberRepo;
    @Mock private AuditService auditService;

    @InjectMocks
    private SportsAuctionTeamContactService service;

    @Test
    void listsCaptainFirstThenSoldPlayersWithTheBestKnownNumber() {
        AppUser captain = AppUser.builder().id(1L).fullName("Asha").phone("9000000001").flatNo("101").build();
        AppUser parent = AppUser.builder().id(2L).fullName("Kiran").phone("9000000002").flatNo("202").build();
        SportsAuctionConfig config = SportsAuctionConfig.builder().id(7L)
                .event(SportsEvent.builder().id(10L).build()).build();
        SportsAuctionTeam team = SportsAuctionTeam.builder().id(5L).config(config).captainUser(captain)
                .players(List.of(
                        player(31L, "Kiran", parent, SportsAuctionPlayer.PlayerStatus.SOLD),
                        player(32L, "Anu", parent, SportsAuctionPlayer.PlayerStatus.SOLD),
                        player(33L, "Gone", parent, SportsAuctionPlayer.PlayerStatus.WITHDRAWN)))
                .build();
        when(teamRepo.findByIdWithPlayers(5L)).thenReturn(Optional.of(team));
        when(registrationRepo.findByEventIdAndStatus(10L, SportsEventRegistration.RegistrationStatus.CONFIRMED))
                .thenReturn(List.of(SportsEventRegistration.builder()
                        .user(parent).playerName("Kiran").phone("9111111111").build()));
        when(familyMemberRepo.findByUserIdAndNameIgnoreCase(2L, "Anu"))
                .thenReturn(List.of(FamilyMember.builder().name("Anu").phone("9222222222").build()));

        List<SportsAuctionTeamContactResponse> rows = service.contacts(5L);

        assertThat(rows).extracting(SportsAuctionTeamContactResponse::name).containsExactly("Asha", "Anu", "Kiran");
        assertThat(rows).extracting(SportsAuctionTeamContactResponse::phone)
                .containsExactly("9000000001", "9222222222", "9111111111");
        assertThat(rows.get(0).captain()).isTrue();
        assertThat(rows.get(2).flatNumber()).contains("202");
    }

    @Test
    void findsAPlayerWithoutAnAccountByNameOnlyWhenTheNameIsUnique() {
        AppUser asha = AppUser.builder().id(1L).fullName("Asha").phone("9000000001").flatNo("101").build();
        AppUser other = AppUser.builder().id(2L).fullName("Kiran").phone("9000000002").build();
        SportsAuctionConfig config = SportsAuctionConfig.builder().id(7L)
                .event(SportsEvent.builder().id(10L).build()).build();
        SportsAuctionTeam team = SportsAuctionTeam.builder().id(5L).config(config)
                .players(List.of(
                        player(31L, "Asha", null, SportsAuctionPlayer.PlayerStatus.SOLD),
                        player(32L, "Ravi", null, SportsAuctionPlayer.PlayerStatus.SOLD)))
                .build();
        when(teamRepo.findByIdWithPlayers(5L)).thenReturn(Optional.of(team));
        when(registrationRepo.findByEventIdAndStatus(10L, SportsEventRegistration.RegistrationStatus.CONFIRMED))
                .thenReturn(List.of(
                        SportsEventRegistration.builder().user(asha).playerName("Asha").build(),
                        SportsEventRegistration.builder().user(asha).playerName("Ravi").phone("9333333333").build(),
                        SportsEventRegistration.builder().user(other).playerName("Ravi").phone("9444444444").build()));

        List<SportsAuctionTeamContactResponse> rows = service.contacts(5L);

        assertThat(rows.get(0).phone()).isEqualTo("9000000001");
        assertThat(rows.get(0).flatNumber()).contains("101");
        assertThat(rows.get(1).phone()).isNull();
    }

    private static SportsAuctionPlayer player(Long id, String name, AppUser user, SportsAuctionPlayer.PlayerStatus status) {
        return SportsAuctionPlayer.builder().id(id).playerName(name).user(user).status(status).build();
    }
}
