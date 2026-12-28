package com.manacommunity.api.unit.controller;

import com.manacommunity.api.hrm.enums.HrOrganizationType;
import com.manacommunity.api.sportsops.controller.MerchandiseController;
import com.manacommunity.api.sportsops.controller.SponsorController;
import com.manacommunity.api.sportsops.entity.TournamentMerchandise;
import com.manacommunity.api.sportsops.entity.TournamentSponsor;
import com.manacommunity.api.sportsops.repository.TournamentMerchandiseRepository;
import com.manacommunity.api.sportsops.repository.TournamentSponsorRepository;
import com.manacommunity.api.sportsops.service.MerchandiseService;
import com.manacommunity.api.sportsops.service.SponsorService;
import com.manacommunity.api.user.security.UserPrincipal;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class HrmAndSportsOpsFixesTest {

    @Test
    void hrOrganizationTypeIncludesRwaAsSocietyAssociation() {
        assertThat(HrOrganizationType.valueOf("RWA")).isEqualTo(HrOrganizationType.RWA);
        assertThat(HrOrganizationType.RWA.isSocietyAssociation()).isTrue();
        assertThat(HrOrganizationType.APARTMENT_ASSOCIATION.isSocietyAssociation()).isTrue();
        assertThat(HrOrganizationType.RESTAURANT.isSocietyAssociation()).isFalse();
    }

    @Test
    void sponsorAndMerchandiseControllersSupportOptionalTournamentId() {
        TournamentSponsorRepository sponsorRepo = mock(TournamentSponsorRepository.class);
        TournamentSponsor s = new TournamentSponsor();
        when(sponsorRepo.findByCommunityId(2L)).thenReturn(List.of(s));
        SponsorController sponsorController = new SponsorController(new SponsorService(sponsorRepo));

        TournamentMerchandiseRepository merchRepo = mock(TournamentMerchandiseRepository.class);
        TournamentMerchandise m = new TournamentMerchandise();
        when(merchRepo.findByCommunityIdAndIsAvailableTrue(2L)).thenReturn(List.of(m));
        MerchandiseController merchController = new MerchandiseController(new MerchandiseService(merchRepo, null));

        UserPrincipal principal = mock(UserPrincipal.class);
        when(principal.getUserId()).thenReturn(6L);
        when(principal.getCommunityId()).thenReturn(2L);

        assertThat(sponsorController.getForTournament(null, principal)).containsExactly(s);
        assertThat(merchController.getItems(null, principal)).containsExactly(m);

        UserPrincipal standalone = mock(UserPrincipal.class);
        when(standalone.getUserId()).thenReturn(7L);
        when(standalone.getCommunityId()).thenReturn(null);
        assertThat(sponsorController.getForTournament(null, standalone)).isEmpty();
        assertThat(merchController.getItems(null, standalone)).isEmpty();
    }
}
